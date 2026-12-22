use asymptotic::{
    map::Tile,
    query::Query,
    world::{Pair, World},
};
use eframe::egui::Context;
use std::{
    collections::BinaryHeap,
    sync::{
        Arc,
        mpsc::{self, Receiver, SyncSender},
    },
    thread,
};

pub fn spawn<T: Send + 'static>(
    ctx: &Context,
    task: impl FnOnce() -> T + Send + 'static,
) -> Receiver<T> {
    let (tx, rx) = mpsc::channel();
    let ctx = ctx.clone();
    thread::spawn(move || {
        let _ = tx.send(task());
        ctx.request_repaint();
    });
    rx
}

pub type Key = (Pair, Option<i32>);

pub struct Loader {
    pub jobs: SyncSender<Key>,
    pub ready: Receiver<(Key, Tile)>,
}

impl Loader {
    pub fn new(ctx: &Context, world: Arc<World>) -> Self {
        let (jobs, queue) = mpsc::sync_channel::<Key>(6);
        let (finished, ready) = mpsc::sync_channel(6);
        let ctx = ctx.clone();
        thread::spawn(move || {
            for key in queue {
                if finished
                    .send((key, Tile::load(&world, key.0, key.1)))
                    .is_err()
                {
                    break;
                }
                ctx.request_repaint();
            }
        });
        Self { jobs, ready }
    }
}

#[derive(Clone, Debug)]
pub struct Hit {
    pub pos: [i32; 3],
    pub id: String,
}
#[derive(Default)]
pub struct Progress {
    pub done: usize,
    pub failed: usize,
    pub count: u64,
    pub nearest: Vec<Hit>,
}

pub fn search(ctx: &Context, world: Arc<World>, origin: Pair, query: Query) -> Receiver<Progress> {
    let (sender, receiver) = mpsc::sync_channel(1);
    let ctx = ctx.clone();
    thread::spawn(move || {
        let mut best: BinaryHeap<(i64, [i32; 3], String)> = BinaryHeap::new();
        let mut report = Progress::default();
        for &(cx, cz) in world.tiles.values().flatten() {
            match world.chunk((cx, cz)) {
                Err(_) => report.failed += 1,
                Ok(chunk) => chunk.search(
                    |b| query.matches(b),
                    |x, y, z, b| {
                        report.count += 1;
                        let (x, z) = (x + cx * 16, z + cz * 16);
                        let d = i64::from(x - origin.0).pow(2) + i64::from(z - origin.1).pow(2);
                        let pos = [x, y, z];
                        if best.len() < 64 {
                            best.push((d, pos, b.short().to_owned()));
                        } else if best
                            .peek()
                            .is_some_and(|(distance, xyz, _)| (d, pos) < (*distance, *xyz))
                        {
                            *best.peek_mut().unwrap() = (d, pos, b.short().to_owned());
                        }
                    },
                ),
            }
            report.done += 1;
            if report.done % 32 == 0 || report.done == world.count {
                report.nearest = best
                    .clone()
                    .into_sorted_vec()
                    .into_iter()
                    .map(|(_, pos, id)| Hit { pos, id })
                    .collect();
                let update = Progress {
                    done: report.done,
                    failed: report.failed,
                    count: report.count,
                    nearest: std::mem::take(&mut report.nearest),
                };
                if report.done == world.count {
                    // Wake the consumer before waiting for space for the final update.
                    ctx.request_repaint();
                    let _ = sender.send(update);
                } else if let Err(mpsc::TrySendError::Disconnected(_)) = sender.try_send(update) {
                    break;
                }
                ctx.request_repaint();
            }
        }
    });
    receiver
}
