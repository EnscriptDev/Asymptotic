use asymptotic::world::World;
use fastnbt::LongArray;
use flate2::{
    Compression,
    write::{GzEncoder, ZlibEncoder},
};
use serde::Serialize;
use std::{fs, io::Write};
use tempfile::{TempDir, tempdir};

#[derive(Serialize)]
#[allow(non_snake_case)]
struct Fixture {
    xPos: i32,
    zPos: i32,
    sections: Vec<Section>,
}
#[derive(Serialize)]
#[allow(non_snake_case)]
struct Section {
    Y: i8,
    block_states: States,
}
#[derive(Serialize)]
struct States {
    palette: Vec<serde_json::Value>,
    #[serde(skip_serializing_if = "Option::is_none")]
    data: Option<LongArray>,
}

fn nbt() -> Vec<u8> {
    use serde_json::json;
    // With 17 states, entry 12 starts at bit 0 of word 1 (four unused bits per word).
    let mut palette = vec![json!({"Name":"minecraft:air"})];
    palette.extend((1..16).map(|i| json!({"Name":format!("test:block_{i}")})));
    palette.push(json!({"Name":"minecraft:lever","Properties":{"powered":"true"}}));
    let mut words = vec![0i64; 342];
    words[1] = 16;
    words[341] = 1 << 15;
    fastnbt::to_bytes(&Fixture {
        xPos: -1,
        zPos: -33,
        sections: vec![
            Section {
                Y: -2,
                block_states: States {
                    palette: vec![json!({"Name":"minecraft:stone"})],
                    data: None,
                },
            },
            Section {
                Y: -1,
                block_states: States {
                    palette,
                    data: Some(LongArray::new(words)),
                },
            },
        ],
    })
    .unwrap()
}

fn region(codec: u8, data: &[u8]) -> TempDir {
    let dir = tempdir().unwrap();
    let path = dir.path().join("region");
    fs::create_dir(&path).unwrap();
    let mut file = vec![0u8; 16384];
    file[4092..4096].copy_from_slice(&[0, 0, 2, 2]);
    file[8196] = codec;
    let inline = if codec & 128 == 0 {
        data
    } else {
        fs::write(path.join("c.-1.-33.mcc"), data).unwrap();
        &[]
    };
    file[8192..8196].copy_from_slice(&(1 + inline.len() as u32).to_be_bytes());
    file[8197..8197 + inline.len()].copy_from_slice(inline);
    fs::write(path.join("r.-1.-2.mca"), file).unwrap();
    dir
}
fn lz4(data: &[u8]) -> Vec<u8> {
    let mut result = b"LZ4Block\x26".to_vec();
    let compressed = lz4_flex::block::compress(data);
    let sum = twox_hash::XxHash32::oneshot(0x9747b28c, data) & 0xfffffff;
    for word in [compressed.len() as u32, data.len() as u32, sum] {
        result.extend(word.to_le_bytes());
    }
    result.extend(compressed);
    result.extend(b"LZ4Block\x16");
    result.extend([0; 12]);
    result
}
#[test]
fn packed_and_uniform_sections_in_each_codec() {
    let bytes = nbt();
    let mut gzip = GzEncoder::new(Vec::new(), Compression::fast());
    gzip.write_all(&bytes).unwrap();
    let mut zlib = ZlibEncoder::new(Vec::new(), Compression::fast());
    zlib.write_all(&bytes).unwrap();
    for (codec, data) in [
        (1, gzip.finish().unwrap()),
        (2, zlib.finish().unwrap()),
        (3, bytes.clone()),
        (4, lz4(&bytes)),
        (131, bytes),
    ] {
        let dir = region(codec, &data);
        let world = World::open(dir.path()).unwrap();
        assert_eq!(world.center(), (-8, -520));
        assert_eq!(world.tiles[&(-1, -5)], vec![(-1, -33)]);
        let chunk = world.chunk((-1, -33)).unwrap();
        assert_eq!(chunk.column(0, None).unwrap().0, -17);
        assert_eq!(chunk.column(255, None).unwrap().0, -1);
        assert!(chunk.column(12, Some(-15)).unwrap().1.air());
        assert_eq!(chunk.column(12, None).unwrap().1.state(), "powered=true");
        let mut hits = vec![];
        chunk.find("minecraft:lever", |x, y, z, _| hits.push((x, y, z)));
        assert_eq!(hits, vec![(12, -16, 0)]);
    }
}

#[test]
fn reject_damaged_chunks() {
    let mut data = lz4(&nbt());
    data[17] ^= 1;
    for (codec, bytes) in [(4, data), (3, vec![10, 0]), (9, vec![]), (2, vec![0; 6])] {
        let dir = region(codec, &bytes);
        let world = World::open(dir.path()).unwrap();
        assert!(world.chunk((-1, -33)).is_err());
        assert!(world.chunk((-2, -33)).is_err());
    }
}

#[test]
fn map_inspection_and_export_agree_across_negative_tile_boundaries() {
    use asymptotic::map::{Tile, export};
    let dir = region(3, &nbt());
    let world = World::open(dir.path()).unwrap();
    let tile = Tile::load(&world, (-1, -5), None);
    assert_eq!(tile.inspect(-4, -528).unwrap().1.short(), "lever");
    assert!(
        Tile::load(&world, (-1, -5), Some(-15))
            .inspect(-4, -528)
            .unwrap()
            .1
            .air()
    );
    let mut png = vec![];
    export(&world, None, (-4, -528), (5, 17), &mut png).unwrap();
    let mut reader = png::Decoder::new(&png[..]).read_info().unwrap();
    let mut pixels = vec![0; reader.output_buffer_size()];
    reader.next_frame(&mut pixels).unwrap();
    assert_eq!(pixels[3], 255);
    assert_eq!(pixels[19], 0);
    assert_eq!(pixels[323], 0);
}

#[test]
fn modern_dimensions_resolve_from_save_or_region() {
    let dir = region(3, &nbt());
    let dimension = dir.path().join("dimensions/minecraft/overworld");
    fs::create_dir_all(&dimension).unwrap();
    let path = dimension.join("region");
    fs::rename(dir.path().join("region"), &path).unwrap();
    for root in [dir.path(), &dimension, &path] {
        assert_eq!(World::open(root).unwrap().count, 1);
    }
}

#[test]
fn survey_commands_return_consistent_json_lines() {
    let dir = region(3, &nbt());
    let run = |args: &[&str]| {
        std::process::Command::new(env!("CARGO_BIN_EXE_survey"))
            .arg(dir.path())
            .args(args)
            .output()
            .unwrap()
    };
    let block = run(&["get", "-4", "-16", "-528"]);
    let matches = run(&["find", "lever"]);
    assert!(block.status.success() && matches.status.success());
    assert_eq!(block.stdout, matches.stdout);
    let json: serde_json::Value = serde_json::from_slice(&block.stdout).unwrap();
    assert_eq!(json["state"]["powered"], "true");
    assert!(run(&["check"]).status.success());
    assert!(!run(&["get", "0", "0", "0"]).status.success());
}

#[test]
fn nested_legacy_chunks_use_the_same_palette_decoder() {
    #[allow(non_snake_case)]
    #[derive(Serialize)]
    struct Legacy {
        DataVersion: i32,
        Level: Level,
    }
    #[allow(non_snake_case)]
    #[derive(Serialize)]
    struct Level {
        xPos: i32,
        zPos: i32,
        Sections: Vec<LegacySection>,
    }
    #[allow(non_snake_case)]
    #[derive(Serialize)]
    struct LegacySection {
        Y: i8,
        Palette: Vec<serde_json::Value>,
        BlockStates: LongArray,
    }

    let mut packed = vec![0i64; 256];
    packed[255] = 1 << 60;
    let mut save = Legacy {
        DataVersion: 2586,
        Level: Level {
            xPos: -1,
            zPos: -33,
            Sections: vec![LegacySection {
                Y: 3,
                Palette: vec![
                    serde_json::json!({"Name":"minecraft:air"}),
                    serde_json::json!({"Name":"minecraft:repeater","Properties":{"delay":"4"}}),
                ],
                BlockStates: LongArray::new(packed),
            }],
        },
    };
    let read = |s: &Legacy| {
        let dir = region(3, &fastnbt::to_bytes(s).unwrap());
        World::open(dir.path()).unwrap().chunk((-1, -33))
    };
    let chunk = read(&save).unwrap();
    let (y, block) = chunk.column(255, None).unwrap();
    assert_eq!((y, block.short()), (63, "repeater"));
    assert_eq!(block.state(), "delay=4");
    assert!(chunk.column(255, Some(62)).unwrap().1.air());
    let mut hits = vec![];
    chunk.find("minecraft:repeater", |x, y, z, _| hits.push((x, y, z)));
    assert_eq!(hits, vec![(15, 63, 15)]);
    save.DataVersion = 2230;
    assert!(read(&save).is_err());
}

#[test]
fn compact_palettes_support_plain_and_wrapped_identifiers() {
    use serde_json::json;
    let mut data = vec![0i64; 256];
    data[0] = 1;
    let bytes = fastnbt::to_bytes(&Fixture {
        xPos: -1,
        zPos: -33,
        sections: vec![
            Section {
                Y: 0,
                block_states: States {
                    palette: vec![json!("minecraft:bedrock")],
                    data: None,
                },
            },
            Section {
                Y: 1,
                block_states: States {
                    palette: vec![
                        json!({"":"minecraft:stone"}),
                        json!({"id":"minecraft:oak_leaves","properties":{"distance":"2"}}),
                    ],
                    data: Some(LongArray::new(data)),
                },
            },
        ],
    })
    .unwrap();
    let dir = region(3, &bytes);
    let chunk = World::open(dir.path()).unwrap().chunk((-1, -33)).unwrap();
    assert_eq!(chunk.column(0, Some(1)).unwrap().1.short(), "bedrock");
    assert_eq!(chunk.column(1, None).unwrap().1.short(), "stone");
    let leaves = chunk.column(0, Some(16)).unwrap().1;
    assert_eq!(leaves.short(), "oak_leaves");
    assert_eq!(leaves.state(), "distance=2");
}

#[test]
fn empty_regions_are_placeholders_but_partial_headers_are_reported() {
    let dir = region(3, &nbt());
    let path = dir.path().join("region/r.0.0.mca");
    fs::write(&path, []).unwrap();
    assert!(World::open(dir.path()).unwrap().warnings.is_empty());
    fs::write(&path, [0; 100]).unwrap();
    assert_eq!(World::open(dir.path()).unwrap().warnings.len(), 1);
}

#[test]
fn palette_query_matches_groups_and_saved_state_in_cli() {
    use asymptotic::query::{Query, groups};
    let dir = region(3, &nbt());
    let chunk = World::open(dir.path()).unwrap().chunk((-1, -33)).unwrap();
    let lever = chunk.column(12, None).unwrap().1;
    for name in groups() {
        assert_eq!(
            Query::parse(&format!("#{name}")).unwrap().matches(lever),
            name == "Redstone"
        );
    }
    for invalid in [
        "#unknown",
        "air[",
        "test:",
        "lever[powered]",
        "lever[a=b,a=c]",
    ] {
        assert!(Query::parse(invalid).is_err());
    }
    for (name, count) in [
        ("#redstone", 1),
        ("lever[powered=true]", 1),
        ("minecraft:lever[powered=false]", 0),
        ("#storage", 0),
        ("test:block_1", 1),
    ] {
        let result = std::process::Command::new(env!("CARGO_BIN_EXE_survey"))
            .arg(dir.path())
            .args(["find", name])
            .output()
            .unwrap();
        assert!(result.status.success());
        assert_eq!(result.stdout.iter().filter(|&&b| b == b'\n').count(), count);
    }
}
