//! Latest complete frame wins. Never combine samples across targets or sessions.
use serde::Deserialize;
use std::{
    collections::{BTreeMap, VecDeque},
    net::UdpSocket,
    time::{Duration, Instant},
};

pub const ADDRESS: &str = "127.0.0.1:42781";
const TIMEOUT: Duration = Duration::from_millis(1500);

#[derive(Debug, Deserialize)]
pub struct Point {
    pub name: String,
    pub x: f64,
    pub y: f64,
    pub z: f64,
    pub ping: i32,
}
impl Point {
    pub fn distance(&self, to: &Point) -> f64 {
        (to.x - self.x).hypot(to.z - self.z).hypot(to.y - self.y)
    }
    fn valid(&self) -> bool {
        self.name.len() <= 128
            && [self.x, self.y, self.z]
                .iter()
                .all(|v| v.abs() <= 32_000_000.)
    }
}

#[derive(Deserialize, Debug)]
pub struct Probe {
    pub id: String,
    pub x: i32,
    pub y: i32,
    pub z: i32,
    pub light: u8,
    pub sky: u8,
    pub input: u8,
    pub signal: u8,
    pub state: BTreeMap<String, String>,
}
#[derive(Deserialize, Debug)]
#[serde(rename_all = "camelCase")]
pub struct Frame {
    version: u8,
    session: String,
    pub tick: u64,
    pub dimension: String,
    #[serde(default)]
    pub game: String,
    pub me: Point,
    pub yaw: f32,
    pub players: Vec<Point>,
    #[serde(default)]
    pub radar: bool,
    pub pinned: bool,
    pub probe: Option<Probe>,
}
impl Frame {
    fn valid(&self) -> bool {
        self.version == 1
            && self.session.len() <= 64
            && self.dimension.len() <= 256
            && self.game.len() <= 32
            && self.yaw.is_finite()
            && self.me.valid()
            && self.players.len() <= 128
            && self.players.iter().all(Point::valid)
            && self.probe.as_ref().is_none_or(|p| {
                p.id.len() <= 256
                    && p.state.len() <= 128
                    && [p.light, p.sky, p.signal, p.input].iter().all(|&v| v <= 15)
            })
    }
    fn target(&self) -> Option<(i32, i32, i32)> {
        self.probe.as_ref().map(|p| (p.x, p.y, p.z))
    }
}

#[derive(Default)]
pub struct Feed {
    pub frame: Option<Frame>,
    pub history: VecDeque<(u64, u8)>,
    last: Option<Instant>,
    pub trails: BTreeMap<String, VecDeque<(u64, f64, f64)>>,
}

impl Feed {
    pub fn poll(&mut self, socket: &UdpSocket) {
        let mut bytes = [0; 65536];
        for _ in 0..256 {
            let Ok((size, peer)) = socket.recv_from(&mut bytes) else {
                break;
            };
            if peer.ip().is_loopback() {
                self.accept(&bytes[..size], Instant::now());
            }
        }
        self.expire(Instant::now());
    }
    fn expire(&mut self, now: Instant) {
        if self.last.is_some_and(|t| now.duration_since(t) >= TIMEOUT) {
            *self = Self::default();
        }
    }
    fn accept(&mut self, data: &[u8], now: Instant) {
        self.expire(now);
        let Ok(next) = serde_json::from_slice::<Frame>(data) else {
            return;
        };
        if !next.valid() {
            return;
        }
        if let Some(old) = &self.frame {
            let same = old.session == next.session && old.dimension == next.dimension;
            if same && old.tick >= next.tick {
                return;
            }
            if !same {
                self.trails.clear();
            }
            if !same || old.target() != next.target() {
                self.history.clear();
            }
        }
        self.trails
            .retain(|name, _| next.players.iter().any(|p| p.name == *name));
        for p in &next.players {
            let trail = self.trails.entry(p.name.clone()).or_default();
            while trail.front().is_some_and(|&(t, _, _)| next.tick - t >= 100) {
                trail.pop_front();
            }
            trail.push_back((next.tick, p.x, p.z));
        }
        if let Some(p) = &next.probe {
            self.history.push_back((next.tick, p.signal));
            while self
                .history
                .front()
                .is_some_and(|&(tick, _)| next.tick - tick >= 200)
            {
                self.history.pop_front();
            }
        }
        self.frame = Some(next);
        self.last = Some(now);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample(tick: u64, x: i32, signal: u8) -> Vec<u8> {
        serde_json::to_vec(&serde_json::json!({
            "version":1,"session":"a","tick":tick,"dimension":"minecraft:overworld",
            "me":{"name":"West","x":0,"y":64,"z":-21,"ping":20},"yaw":30,
            "players":[{"name":"East","x":3,"y":68,"z":-21,"ping":45}],
            "pinned":true,"probe":{"id":"minecraft:lever","x":x,"y":6,"z":2,
            "light":0,"sky":15,"input":0,"signal":signal,"state":{"powered":"true"}}
        }))
        .unwrap()
    }

    #[test]
    fn discard_tracks_on_departure_and_session_change() {
        let mut feed = Feed::default();
        let now = Instant::now();
        feed.accept(&sample(20, 3, 1), now);
        let mut frame: serde_json::Value = serde_json::from_slice(&sample(1, 3, 0)).unwrap();
        frame["session"] = "b".into();
        feed.accept(&serde_json::to_vec(&frame).unwrap(), now);
        assert_eq!(feed.trails["East"].len(), 1);
        assert_eq!(feed.history.len(), 1);
        frame["players"] = serde_json::json!([]);
        frame["tick"] = 2.into();
        feed.accept(&serde_json::to_vec(&frame).unwrap(), now);
        assert!(feed.trails.is_empty());
        assert_eq!(feed.history.len(), 2);
    }

    #[test]
    fn frame_is_atomic_and_expires() {
        let mut feed = Feed::default();
        let now = Instant::now();
        for t in 1..=250 {
            feed.accept(&sample(t, 1, 3), now);
        }
        assert_eq!(feed.history.len(), 200);
        assert_eq!(feed.trails["East"].len(), 100);
        for bad in [sample(251, 1, 20), sample(2, 1, 4), vec![123]] {
            feed.accept(&bad, now);
        }
        assert_eq!(feed.history.back(), Some(&(250, 3)));
        feed.accept(&sample(252, 2, 15), now);
        assert_eq!(feed.history.len(), 1);
        let f = feed.frame.as_ref().unwrap();
        assert_eq!(f.me.distance(&f.players[0]), 5.);
        feed.expire(now + TIMEOUT);
        assert!(feed.history.is_empty() && feed.frame.is_none());
    }
}
