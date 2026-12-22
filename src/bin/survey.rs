//! Scriptable block queries with one JSON object per match.
use anyhow::{Context, Result, bail, ensure};
use asymptotic::{
    query::Query,
    world::{Block, World},
};
use std::{
    io::{self, Write},
    path::Path,
};

fn emit(out: &mut impl Write, x: i32, y: i32, z: i32, b: &Block) -> Result<()> {
    let row = serde_json::json!({"x":x,"y":y,"z":z,"id":b.name,"state":b.properties});
    writeln!(out, "{row}")?;
    Ok(())
}

fn main() -> Result<()> {
    let args: Vec<_> = std::env::args().skip(1).collect();
    if args.is_empty() || args[0] == "--help" {
        println!(
            "survey SAVE get X Y Z\nsurvey SAVE find BLOCK_ID[PROPERTY=VALUE] or '#storage'\nsurvey SAVE check"
        );
        return Ok(());
    }
    let world = World::open(Path::new(&args[0]))?;
    let mut out = io::BufWriter::new(io::stdout().lock());
    let mut failed = world.warnings.len();
    for warning in &world.warnings {
        eprintln!("{warning}");
    }
    match &args[1..] {
        [cmd, x, y, z] if cmd == "get" => {
            let (x, y, z) = (x.parse::<i32>()?, y.parse::<i32>()?, z.parse::<i32>()?);
            let chunk = world.chunk((x.div_euclid(16), z.div_euclid(16)))?;
            let index = (x.rem_euclid(16) + 16 * z.rem_euclid(16)) as usize;
            let (_, block) = chunk.column(index, Some(y)).context("Section not saved")?;
            emit(&mut out, x, y, z, block)?;
        }
        [cmd] if cmd == "check" => scan(&world, &mut failed, |_, _, _| Ok(()))?,
        [cmd, id] if cmd == "find" => {
            let query = Query::parse(id)?;
            scan(&world, &mut failed, |x, z, chunk| {
                let mut result = Ok(());
                chunk.search(
                    |b| query.matches(b),
                    |dx, y, dz, block| {
                        if result.is_ok() {
                            result = emit(&mut out, x * 16 + dx, y, z * 16 + dz, block);
                        }
                    },
                );
                result
            })?;
        }
        _ => bail!("See survey --help"),
    }
    out.flush()?;
    ensure!(failed == 0, "{failed} unreadable chunks or regions");
    Ok(())
}

fn scan(
    world: &World,
    failed: &mut usize,
    mut visit: impl FnMut(i32, i32, &asymptotic::world::Chunk) -> Result<()>,
) -> Result<()> {
    let mut keys: Vec<_> = world.tiles.values().flatten().copied().collect();
    keys.sort_unstable_by_key(|&(x, z)| (z.div_euclid(32), x.div_euclid(32), z, x));
    for (x, z) in keys {
        match world.chunk((x, z)) {
            Ok(chunk) => visit(x, z, &chunk)?,
            Err(err) => {
                *failed += 1;
                eprintln!("Chunk {x}, {z}: {err:#}");
            }
        }
    }
    eprintln!("Scanned {} chunks", world.count);
    Ok(())
}
