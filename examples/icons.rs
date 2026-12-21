//! Generate an iconset for the macOS bundle.
use std::{fs::File, path::PathBuf};

fn main() -> anyhow::Result<()> {
    let directory = PathBuf::from(std::env::args_os().nth(1).expect("output directory"));
    for points in [16, 32, 128, 256, 512] {
        for scale in [1, 2] {
            let size = points * scale;
            let suffix = if scale == 1 { "" } else { "@2x" };
            let file = File::create(directory.join(format!("icon_{points}x{points}{suffix}.png")))?;
            let mut encoder = png::Encoder::new(file, size, size);
            encoder.set_color(png::ColorType::Rgba);
            encoder.set_depth(png::BitDepth::Eight);
            encoder
                .write_header()?
                .write_image_data(&asymptotic::icon::pixels(size))?;
        }
    }
    Ok(())
}
