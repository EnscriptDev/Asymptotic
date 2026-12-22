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
#[derive(Debug, Deserialize)]
pub struct Hit {
    pub id: String,
    pub x: i32,
    pub y: i32,
    pub z: i32,
}

impl Hit {
    pub fn distance(&self, point: &Point) -> f64 {
        (self.x as f64 + 0.5 - point.x)
            .hypot(self.y as f64 + 0.5 - point.y)
            .hypot(self.z as f64 + 0.5 - point.z)
    }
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
    #[serde(default)]
    pub scan: Option<String>,
    #[serde(default)]
    pub scan_ready: bool,
    #[serde(default)]
    pub hits: Vec<Hit>,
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
            && self.hits.len() <= 32
            && self
                .scan
                .as_ref()
                .is_none_or(|s| !s.is_empty() && s.len() <= 256)
            && (self.scan.is_some() || self.hits.is_empty())
            && self
                .hits
                .iter()
                .all(|h| !h.id.is_empty() && h.id.len() <= 256 && h.distance(&self.me) <= 25.)
            && self.players.len() <= 128
            && self.players.iter().all(Point::valid)
            && self
                .players
                .iter()
                .map(|p| &p.name)
                .collect::<std::collections::HashSet<_>>()
                .len()
                == self.players.len()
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

#[derive(Default, Debug, PartialEq)]
pub struct Timing {
    pub period: Option<u64>,
    pub high: Option<u64>,
}

impl Feed {
    /// Use only observed edges. An interrupted run cannot establish a pulse length.
    pub fn timing(&self) -> Timing {
        let mut out = Timing::default();
        let mut rise = None;
        let mut previous = None;
        for &(tick, value) in &self.history {
            if let Some((t, old)) = previous {
                if tick - t != 1 {
                    rise = None;
                    out = Timing::default();
                } else if old == 0 && value > 0 {
                    out.period = rise.map(|start| tick - start);
                    rise = Some(tick);
                } else if old > 0 && value == 0 {
                    out.high = rise.map(|start| tick - start);
                }
            }
            previous = Some((tick, value));
        }
        out
    }

    /// Mean horizontal speed over the most recent half second at 20 ticks/s.
    pub fn speed(&self, name: &str) -> Option<f64> {
        let mut points = self.trails.get(name)?.iter().rev();
        let mut prev = points.next()?;
        let mut sum = 0.;
        for _ in 0..10 {
            let next = points.next()?;
            if prev.0 - next.0 != 1 {
                return None;
            }
            sum += (prev.1 - next.1).hypot(prev.2 - next.2);
            prev = next;
        }
        Some(sum * 2.)
    }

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
            if !same
                || old.target() != next.target()
                || old.probe.as_ref().map(|p| &p.id) != next.probe.as_ref().map(|p| &p.id)
            {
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

    #[test]
    fn pulse_requires_continuous_observed_edges() {
        let mut feed = Feed::default();
        for (t, v) in [15, 0, 15, 8, 0, 0, 15].into_iter().enumerate() {
            feed.history.push_back((t as u64, v));
        }
        assert_eq!(
            feed.timing(),
            Timing {
                period: Some(4),
                high: Some(2)
            }
        );
        feed.history.push_back((8, 0));
        assert_eq!(feed.timing(), Timing::default());
    }
    #[test]
    fn speed_uses_only_contiguous_motion() {
        let mut feed = Feed::default();
        feed.trails.insert(
            "A".into(),
            (0..11).map(|t| (t, t as f64 * 0.25, 0.)).collect(),
        );
        assert_eq!(feed.speed("A"), Some(5.));
        feed.trails.get_mut("A").unwrap().push_back((13, 3., 0.));
        assert_eq!(feed.speed("A"), None);
    }
    #[test]
    fn reject_invalid_scans_and_repeated_players() {
        let mut f: serde_json::Value = serde_json::from_slice(&sample(2, 1, 0)).unwrap();
        let valid =
            |v: &serde_json::Value| serde_json::from_value::<Frame>(v.clone()).unwrap().valid();
        let hit = serde_json::json!({"id":"minecraft:chest","x":4,"y":64,"z":-21});
        f["hits"] = serde_json::json!([hit]);
        assert!(!valid(&f));
        f["scan"] = "Storage".into();
        assert!(valid(&f));
        f["hits"][0]["x"] = 200.into();
        assert!(!valid(&f));
        f["hits"] = serde_json::json!(vec![hit; 33]);
        assert!(!valid(&f));
        f["hits"] = serde_json::json!([]);
        f["players"] = serde_json::json!(vec![f["players"][0].clone(); 2]);
        assert!(!valid(&f));
    }
}
