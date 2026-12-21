// The same three steps as docs/mark.svg. Use integer coordinates at every size.
pub fn pixels(size: u32) -> Vec<u8> {
    let mut rgba = Vec::with_capacity((size * size * 4) as usize);
    for y in 0..size {
        for x in 0..size {
            let u = ((x * 32 + 16) / size) as i32;
            let v = ((y * 32 + 16) / size) as i32;
            let dx = u - u.clamp(8, 23);
            let dy = v - v.clamp(8, 23);
            let pixel = if dx * dx + dy * dy > 42 {
                [0, 0, 0, 0]
            } else if (6..10).contains(&v) && (13..19).contains(&u)
                || (14..18).contains(&v) && (9..23).contains(&u)
                || (22..26).contains(&v) && (6..26).contains(&u)
            {
                [132, 230, 187, 255]
            } else {
                [27, 33, 39, 255]
            };
            rgba.extend(pixel);
        }
    }
    rgba
}
