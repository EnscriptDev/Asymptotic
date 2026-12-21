use crate::world::{Block, Pair, TILE, World};
use anyhow::{Result, ensure};
use std::{collections::HashMap, io::Write};

#[derive(Clone, Copy, Default)]
struct Cell {
    id: u16,
    height: i16,
}

pub struct Tile {
    cells: Vec<Cell>,
    palette: Vec<Block>,
    pub rgba: Vec<u8>,
    pub errors: Vec<String>,
}

impl Tile {
    pub fn load(world: &World, key: Pair, layer: Option<i32>) -> Self {
        let mut tile = Self {
            cells: vec![Cell::default(); (TILE * TILE) as usize],
            palette: vec![],
            rgba: vec![],
            errors: vec![],
        };
        let mut ids = HashMap::new();
        for &(cx, cz) in world.tiles.get(&key).into_iter().flatten() {
            let chunk = match world.chunk((cx, cz)) {
                Ok(c) => c,
                Err(e) => {
                    tile.errors.push(format!("Chunk {cx}, {cz}: {e}"));
                    continue;
                }
            };
            // Reuse palette entries across columns and chunks, including full state properties.
            let mut local = HashMap::new();
            for i in 0..256 {
                let Some((height, block)) = chunk.column(i, layer) else {
                    continue;
                };
                let id = *local.entry(std::ptr::from_ref(block)).or_insert_with(|| {
                    if let Some(&id) = ids.get(block) {
                        return id;
                    }
                    tile.palette.push(block.clone());
                    let id = tile.palette.len() as u16;
                    ids.insert(block.clone(), id);
                    id
                });
                let x = (cx * 16).rem_euclid(TILE) + i as i32 % 16;
                let z = (cz * 16).rem_euclid(TILE) + i as i32 / 16;
                tile.cells[(z * TILE + x) as usize] = Cell {
                    id,
                    height: height as i16,
                };
            }
        }
        let colors: Vec<_> = tile.palette.iter().map(color).collect();
        for (i, c) in tile.cells.iter().enumerate() {
            if c.id == 0 {
                tile.rgba.extend([0; 4]);
                continue;
            }
            let mut rgb = colors[c.id as usize - 1];
            let north = i
                .checked_sub(TILE as usize)
                .map(|j| tile.cells[j])
                .filter(|n| n.id > 0)
                .unwrap_or(*c);
            let light = ((c.height - north.height) * 12).clamp(-32, 24);
            for v in &mut rgb {
                *v = (*v as i16 + light).clamp(0, 255) as u8;
            }
            tile.rgba.extend(rgb);
            tile.rgba.push(255);
        }
        tile
    }

    pub fn inspect(&self, x: i32, z: i32) -> Option<(i32, &Block)> {
        let cell = self.cells[offset(x, z)];
        Some((
            cell.height as i32,
            self.palette.get(cell.id.checked_sub(1)? as usize)?,
        ))
    }
}

fn offset(x: i32, z: i32) -> usize {
    (z.rem_euclid(TILE) * TILE + x.rem_euclid(TILE)) as usize
}

fn color(block: &Block) -> [u8; 3] {
    let s = block.short();
    if block.air() {
        return [31, 35, 42];
    }
    if s.ends_with("_ore") {
        return match s.split('_').find(|&w| w != "deepslate") {
            Some("diamond") => [87, 242, 232],
            Some("iron") => [227, 178, 142],
            Some("gold") => [255, 205, 55],
            Some("redstone") => [255, 71, 76],
            Some("emerald") => [39, 234, 112],
            Some("coal") => [37, 40, 45],
            Some("lapis") => [53, 92, 197],
            _ => [221, 145, 101],
        };
    }
    for (pattern, rgb) in [
        ("water", [52, 103, 154]),
        ("kelp", [51, 110, 135]),
        ("seagrass", [51, 110, 135]),
        ("lava", [246, 104, 43]),
        ("snow", [225, 237, 238]),
        ("ice", [147, 196, 222]),
        ("leaves", [62, 112, 74]),
        ("moss", [101, 137, 69]),
        ("grass", [117, 162, 83]),
        ("sand", [220, 200, 148]),
        ("terracotta", [183, 104, 77]),
        ("dirt", [135, 96, 71]),
        ("mud", [89, 78, 76]),
        ("path", [185, 152, 97]),
        ("log", [111, 78, 54]),
        ("planks", [181, 139, 93]),
        ("deepslate", [73, 75, 86]),
        ("bedrock", [52, 52, 58]),
        ("granite", [166, 121, 103]),
        ("diorite", [196, 194, 190]),
        ("stone_brick", [119, 122, 120]),
        ("netherrack", [120, 57, 61]),
        ("end_stone", [222, 222, 166]),
        ("obsidian", [50, 39, 75]),
        ("redstone", [220, 60, 52]),
        ("rail", [211, 174, 94]),
        ("chest", [218, 137, 56]),
        ("copper", [197, 119, 77]),
        ("glass", [158, 210, 209]),
        ("torch", [255, 205, 90]),
        ("brick", [157, 89, 72]),
        ("stone", [130, 134, 139]),
        ("gravel", [150, 143, 142]),
        ("tuff", [95, 102, 96]),
    ] {
        if s.contains(pattern) {
            return rgb;
        }
    }
    // Stable fallback for modded palettes.
    let hash = s
        .bytes()
        .fold(0u32, |h, v| h.wrapping_mul(31).wrapping_add(v as u32));
    [0, 8, 16].map(|shift| 80 + ((hash >> shift) & 95) as u8)
}

pub fn tile_key(x: i32, z: i32) -> Pair {
    (x.div_euclid(TILE), z.div_euclid(TILE))
}

pub fn export(
    world: &World,
    layer: Option<i32>,
    min: Pair,
    size: (u32, u32),
    out: impl Write,
) -> Result<()> {
    let (w, h) = size;
    ensure!(
        (1..=8192).contains(&w) && (1..=8192).contains(&h),
        "Export up to 8192 × 8192 blocks"
    );
    let mut enc = png::Encoder::new(out, w, h);
    enc.set_color(png::ColorType::Rgba);
    enc.set_depth(png::BitDepth::Eight);
    let mut writer = enc.write_header()?;
    let mut stream = writer.stream_writer()?;
    let mut row = vec![0; w as usize * 4];
    let mut strip = HashMap::new();
    let end = min
        .0
        .checked_add(w as i32)
        .ok_or_else(|| anyhow::anyhow!("Invalid width"))?;
    for dz in 0..h {
        let z = min
            .1
            .checked_add(dz as i32)
            .ok_or_else(|| anyhow::anyhow!("Invalid height"))?;
        if z.rem_euclid(TILE) == 0 {
            strip.clear();
        }
        row.fill(0);
        let mut x = min.0;
        while x < end {
            let key = tile_key(x, z);
            let len = (TILE - x.rem_euclid(TILE)).min(end - x);
            if world.tiles.contains_key(&key) {
                let tile = strip
                    .entry(key)
                    .or_insert_with(|| Tile::load(world, key, layer));
                ensure!(tile.errors.is_empty(), "{}", tile.errors[0]);
                let src = offset(x, z) * 4;
                let dst = (x - min.0) as usize * 4;
                let n = len as usize * 4;
                row[dst..dst + n].copy_from_slice(&tile.rgba[src..src + n]);
            }
            x += len;
        }
        stream.write_all(&row)?;
    }
    stream.finish()?;
    writer.finish()?;
    Ok(())
}
