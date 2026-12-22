//! Read-only access to modern Java Edition Anvil regions.
use anyhow::{Context, Result, bail, ensure};
use fastnbt::LongArray;
use flate2::read::{GzDecoder, ZlibDecoder};
use serde::Deserialize;
use std::{
    collections::{BTreeMap, HashMap},
    fs::{self, File},
    io::{Read, Seek, SeekFrom},
    path::{Path, PathBuf},
};

pub type Pair = (i32, i32);
pub const TILE: i32 = 128;
const LIMIT: usize = 16 << 20;

#[derive(Debug)]
pub struct World {
    pub path: PathBuf,
    pub tiles: HashMap<Pair, Vec<Pair>>,
    pub count: usize,
    pub warnings: Vec<String>,
}

impl World {
    pub fn open(root: &Path) -> Result<Self> {
        let modern = root.join("dimensions/minecraft/overworld/region");
        let path = if modern.is_dir() {
            modern
        } else if root.join("region").is_dir() {
            root.join("region")
        } else {
            root.into()
        };
        let mut world = Self {
            path,
            tiles: HashMap::new(),
            count: 0,
            warnings: vec![],
        };
        for file in fs::read_dir(&world.path).context("Select a Java save or its region folder")? {
            let file = file?;
            let name = file.file_name();
            let Some((rx, rz)) = region_name(&name.to_string_lossy()) else {
                continue;
            };
            let mut header = [0; 4096];
            // Older clients leave zero-byte region files around generated terrain.
            // A nonempty, truncated header is still an error.
            if let Err(e) = File::open(file.path()).and_then(|mut f| {
                if f.metadata()?.len() == 0 {
                    return Ok(());
                }
                f.read_exact(&mut header)
            }) {
                world
                    .warnings
                    .push(format!("{}: {e}", name.to_string_lossy()));
                continue;
            }
            for (i, &slot) in header.as_chunks::<4>().0.iter().enumerate() {
                if slot == [0; 4] {
                    continue;
                }
                let x = rx * 32 + i as i32 % 32;
                let z = rz * 32 + i as i32 / 32;
                let key = ((x * 16).div_euclid(TILE), (z * 16).div_euclid(TILE));
                world.tiles.entry(key).or_default().push((x, z));
                world.count += 1;
            }
        }
        ensure!(
            world.count > 0,
            "No saved chunks here. Select a Java save or a dimension’s region folder."
        );
        Ok(world)
    }

    pub fn center(&self) -> Pair {
        let (x, z) = self
            .tiles
            .values()
            .flatten()
            .min_by_key(|&&(x, z)| (i64::from(x).pow(2) + i64::from(z).pow(2), x, z))
            .unwrap();
        (x * 16 + 8, z * 16 + 8)
    }

    pub fn chunk(&self, (x, z): Pair) -> Result<Chunk> {
        let file = self
            .path
            .join(format!("r.{}.{}.mca", x.div_euclid(32), z.div_euclid(32)));
        let mut f = File::open(file)?;
        let slot = x.rem_euclid(32) + 32 * z.rem_euclid(32);
        f.seek(SeekFrom::Start(slot as u64 * 4))?;
        let mut buf = [0; 4];
        f.read_exact(&mut buf)?;
        let sector = u32::from_be_bytes(buf) >> 8;
        let capacity = buf[3] as usize * 4096;
        ensure!(sector >= 2 && capacity > 0, "Invalid location");
        f.seek(SeekFrom::Start(sector as u64 * 4096))?;
        f.read_exact(&mut buf)?;
        let len = u32::from_be_bytes(buf) as usize;
        ensure!(len > 0 && len <= capacity - 4, "Invalid chunk length");
        let mut codec = [0];
        f.read_exact(&mut codec)?;
        let data = if codec[0] & 128 != 0 {
            ensure!(len == 1, "Invalid external chunk marker");
            bounded(File::open(self.path.join(format!("c.{x}.{z}.mcc")))?)?
        } else {
            let mut data = vec![0; len - 1];
            f.read_exact(&mut data)?;
            data
        };
        let bytes = match codec[0] & 127 {
            1 => bounded(GzDecoder::new(&data[..]))?,
            2 => bounded(ZlibDecoder::new(&data[..]))?,
            3 => data,
            4 => lz4_blocks(&data)?,
            n => bail!("Unsupported compression {n}"),
        };
        let raw = Raw::read(&bytes)?;
        ensure!((raw.x, raw.z) == (x, z), "Misplaced chunk");
        Chunk::decode(raw)
    }
}

fn region_name(name: &str) -> Option<Pair> {
    let (x, z) = name
        .strip_prefix("r.")?
        .strip_suffix(".mca")?
        .split_once('.')?;
    let pair: Pair = (x.parse().ok()?, z.parse().ok()?);
    (pair.0.unsigned_abs() <= 58594 && pair.1.unsigned_abs() <= 58594).then_some(pair)
}

fn bounded(reader: impl Read) -> Result<Vec<u8>> {
    let mut bytes = Vec::new();
    reader.take(LIMIT as u64 + 1).read_to_end(&mut bytes)?;
    ensure!(bytes.len() <= LIMIT, "Chunk exceeds 16 MiB");
    Ok(bytes)
}

// Java's block stream has little-endian headers and a 28-bit streaming checksum.
fn lz4_blocks(mut input: &[u8]) -> Result<Vec<u8>> {
    let mut out = Vec::new();
    loop {
        ensure!(
            input.len() >= 21 && &input[..8] == b"LZ4Block",
            "Invalid LZ4 header"
        );
        let word = |i| u32::from_le_bytes(input[i..i + 4].try_into().unwrap());
        let (token, stored, size, sum) = (input[8], word(9) as usize, word(13) as usize, word(17));
        input = &input[21..];
        if stored == 0 && size == 0 && sum == 0 {
            return Ok(out);
        }
        ensure!(
            stored > 0
                && stored <= input.len()
                && size > 0
                && size <= 1 << (10 + (token & 15))
                && size <= LIMIT - out.len(),
            "Invalid LZ4 length"
        );
        let block = &input[..stored];
        let start = out.len();
        match token >> 4 {
            1 if size == stored => out.extend_from_slice(block),
            2 => {
                out.resize(start + size, 0);
                ensure!(
                    lz4_flex::block::decompress_into(block, &mut out[start..])? == size,
                    "Short LZ4 block"
                );
            }
            _ => bail!("Invalid LZ4 method"),
        }
        let hash = twox_hash::XxHash32::oneshot(0x9747b28c, &out[start..]);
        ensure!(
            sum == hash & 0x0fff_ffff || sum == hash,
            "LZ4 checksum mismatch"
        );
        input = &input[stored..];
    }
}

// Save upgrades can leave both formats in one region. Select per chunk.
#[derive(Deserialize)]
struct Record {
    #[serde(rename = "DataVersion")]
    version: Option<i32>,
    #[serde(rename = "Level")]
    level: Option<Raw>,
    #[serde(rename = "xPos")]
    x: Option<i32>,
    #[serde(rename = "zPos")]
    z: Option<i32>,
    sections: Option<Vec<RawSection>>,
}

#[derive(Deserialize)]
struct Raw {
    #[serde(rename = "xPos")]
    x: i32,
    #[serde(rename = "zPos")]
    z: i32,
    #[serde(alias = "Sections")]
    sections: Vec<RawSection>,
}
impl Raw {
    fn read(bytes: &[u8]) -> Result<Self> {
        let record: Record = fastnbt::from_bytes(bytes).context("Invalid chunk NBT")?;
        if let Some(level) = record.level {
            ensure!(
                record.version.is_some_and(|v| v >= 2566),
                "Expected a Java 1.16 or later save"
            );
            return Ok(level);
        }
        Ok(Self {
            x: record.x.context("Missing xPos")?,
            z: record.z.context("Missing zPos")?,
            sections: record.sections.context("Missing sections")?,
        })
    }
}
#[derive(Deserialize)]
struct RawSection {
    #[serde(rename = "Y")]
    y: i8,
    block_states: Option<States>,
    #[serde(rename = "Palette")]
    palette: Option<Vec<Block>>,
    #[serde(rename = "BlockStates")]
    data: Option<LongArray>,
}
#[derive(Deserialize)]
struct States {
    palette: Vec<Block>,
    data: Option<LongArray>,
}
#[derive(Debug, Clone, PartialEq, Eq, Hash)]
pub struct Block {
    pub name: String,
    pub properties: BTreeMap<String, String>,
}
// Compact palettes use plain strings for default states. In mixed NBT
// lists the same strings are wrapped in a compound under the empty key.
impl<'de> Deserialize<'de> for Block {
    fn deserialize<D: serde::Deserializer<'de>>(de: D) -> Result<Self, D::Error> {
        use serde::de::{MapAccess, Visitor, value::MapAccessDeserializer};
        struct Entry;
        impl<'de> Visitor<'de> for Entry {
            type Value = Block;
            fn expecting(&self, f: &mut std::fmt::Formatter) -> std::fmt::Result {
                f.write_str("a block identifier or palette compound")
            }
            fn visit_str<E>(self, name: &str) -> Result<Block, E> {
                Ok(Block {
                    name: name.into(),
                    properties: BTreeMap::new(),
                })
            }
            fn visit_map<M: MapAccess<'de>>(self, map: M) -> Result<Block, M::Error> {
                #[derive(Deserialize)]
                struct Compound {
                    #[serde(alias = "Name", alias = "")]
                    id: String,
                    #[serde(default, alias = "Properties")]
                    properties: BTreeMap<String, String>,
                }
                let entry = Compound::deserialize(MapAccessDeserializer::new(map))?;
                Ok(Block {
                    name: entry.id,
                    properties: entry.properties,
                })
            }
        }
        de.deserialize_any(Entry)
    }
}
impl Block {
    pub fn short(&self) -> &str {
        self.name.strip_prefix("minecraft:").unwrap_or(&self.name)
    }
    pub fn air(&self) -> bool {
        matches!(self.short(), "air" | "cave_air" | "void_air")
    }
    pub fn state(&self) -> String {
        self.properties
            .iter()
            .map(|(k, v)| format!("{k}={v}"))
            .collect::<Vec<_>>()
            .join(",")
    }
}
pub struct Chunk(Vec<Section>);
struct Section {
    base: i32,
    palette: Vec<Block>,
    indices: Vec<u16>,
}

impl Chunk {
    fn decode(raw: Raw) -> Result<Self> {
        let mut sections = vec![];
        for s in raw.sections {
            let states = match (s.block_states, s.palette, s.data) {
                (Some(states), None, None) => Some(states),
                (None, Some(palette), data) => Some(States { palette, data }),
                (None, None, None) => None, // Light-only section.
                _ => bail!("Conflicting or incomplete section storage"),
            };
            let Some(States { palette, data }) = states else {
                continue;
            };
            let n = palette.len();
            ensure!((1..=4096).contains(&n), "Invalid palette size");
            let mut indices = Vec::new();
            if n > 1 {
                let data = data.context("Missing packed states")?;
                let bits = (n - 1).ilog2().max(3) as usize + 1;
                let per = 64 / bits;
                ensure!(
                    data.len() == 4096usize.div_ceil(per),
                    "Invalid state array length"
                );
                for i in 0..4096 {
                    let id =
                        (data[i / per] as u64 >> (i % per * bits)) as usize & ((1 << bits) - 1);
                    ensure!(id < n, "Invalid palette index");
                    indices.push(id as u16);
                }
            }
            sections.push(Section {
                base: i32::from(s.y) * 16,
                palette,
                indices,
            });
        }
        sections.sort_by_key(|s| -s.base);
        ensure!(
            sections.windows(2).all(|p| p[0].base != p[1].base),
            "Duplicate section"
        );
        Ok(Self(sections))
    }

    // The horizontal index is z*16+x. Y is the slowest varying coordinate.
    pub fn column(&self, index: usize, layer: Option<i32>) -> Option<(i32, &Block)> {
        if index >= 256 {
            return None;
        }
        for s in &self.0 {
            if let Some(y) = layer {
                if (s.base..s.base + 16).contains(&y) {
                    return Some((y, s.at(index + (y - s.base) as usize * 256)));
                }
            } else if s.indices.is_empty() {
                if !s.palette[0].air() {
                    return Some((s.base + 15, &s.palette[0]));
                }
            } else {
                for y in (0..16).rev() {
                    let block = s.at(index + y * 256);
                    if !block.air() {
                        return Some((s.base + y as i32, block));
                    }
                }
            }
        }
        None
    }

    pub fn find(&self, name: &str, hit: impl FnMut(i32, i32, i32, &Block)) {
        self.search(|b| b.name == name, hit)
    }

    pub fn search(
        &self,
        matches: impl Fn(&Block) -> bool,
        mut hit: impl FnMut(i32, i32, i32, &Block),
    ) {
        for s in &self.0 {
            let selected: Vec<bool> = s.palette.iter().map(&matches).collect();
            if !selected.contains(&true) {
                continue;
            }
            for i in 0..4096 {
                let index = s.indices.get(i).copied().unwrap_or(0) as usize;
                if selected[index] {
                    let block = &s.palette[index];
                    hit(
                        (i % 16) as i32,
                        s.base + (i / 256) as i32,
                        (i / 16 % 16) as i32,
                        block,
                    );
                }
            }
        }
    }
}
impl Section {
    fn at(&self, i: usize) -> &Block {
        &self.palette[self.indices.get(i).copied().unwrap_or(0) as usize]
    }
}
