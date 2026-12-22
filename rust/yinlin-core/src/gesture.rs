//! Swipe typing: match the finger path against the ideal path of each dictionary word.
//! The view sends the letter key centres and the raw path; everything else happens here.

const SAMPLES: usize = 32;
const MAX_PATH: usize = 512;
/// Average distance (in key widths) above which nothing is a believable match.
const MAX_COST: f32 = 0.85;
/// How much a common word is preferred, in key widths per unit of ln(score).
const FREQ_WEIGHT: f32 = 0.045;

pub type Point = (f32, f32);

/// Centres of the letter keys, indexed by 'a'..='z'.
pub struct Keys {
    pos: [Option<Point>; 26],
    width: f32,
}

impl Keys {
    /// `spec` is "a,x,y;b,x,y;..." and `width` the width of one letter key.
    pub fn parse(spec: &str, width: f32) -> Self {
        let mut pos = [None; 26];
        for item in spec.split(';') {
            let mut it = item.split(',');
            let (Some(c), Some(x), Some(y)) = (it.next(), it.next(), it.next()) else { continue };
            let c = c.bytes().next().unwrap_or(0).to_ascii_lowercase();
            if let (true, Ok(x), Ok(y)) = (c.is_ascii_lowercase(), x.parse(), y.parse()) {
                pos[usize::from(c - b'a')] = Some((x, y));
            }
        }
        Keys { pos, width: width.max(1.0) }
    }

    fn get(&self, c: u8) -> Option<Point> {
        c.is_ascii_lowercase().then(|| self.pos[usize::from(c - b'a')]).flatten()
    }

    fn near(&self, c: u8, p: Point) -> bool {
        self.get(c).is_some_and(|k| dist(k, p) <= self.width * 1.25)
    }
}

/// "x,y;x,y;..." to points.
pub fn parse_path(src: &str) -> Vec<Point> {
    src.split(';')
        .filter_map(|p| {
            let (x, y) = p.split_once(',')?;
            Some((x.parse().ok()?, y.parse().ok()?))
        })
        .take(MAX_PATH)
        .collect()
}

fn dist(a: Point, b: Point) -> f32 {
    ((a.0 - b.0).powi(2) + (a.1 - b.1).powi(2)).sqrt()
}

fn length(p: &[Point]) -> f32 {
    p.windows(2).map(|w| dist(w[0], w[1])).sum()
}

/// `SAMPLES` points spread evenly along the polyline.
fn resample(p: &[Point]) -> [Point; SAMPLES] {
    let mut out = [p[0]; SAMPLES];
    let total = length(p);
    if total <= 0.0 {
        return out;
    }
    let step = total / (SAMPLES - 1) as f32;
    let (mut seg, mut before) = (0usize, 0.0f32);
    for (i, o) in out.iter_mut().enumerate() {
        let want = step * i as f32;
        while seg + 2 < p.len() && before + dist(p[seg], p[seg + 1]) < want {
            before += dist(p[seg], p[seg + 1]);
            seg += 1;
        }
        let d = dist(p[seg], p[seg + 1]);
        let t = if d > 0.0 { ((want - before) / d).clamp(0.0, 1.0) } else { 0.0 };
        *o = (p[seg].0 + (p[seg + 1].0 - p[seg].0) * t, p[seg].1 + (p[seg + 1].1 - p[seg].1) * t);
    }
    out
}

/// Best words for the path, best first.
pub fn decode<'a>(words: impl Iterator<Item = (&'a str, u32)>, keys: &Keys, path: &[Point], max: usize) -> Vec<String> {
    if path.len() < 2 || max == 0 {
        return Vec::new();
    }
    let (start, end) = (path[0], path[path.len() - 1]);
    let gesture = resample(path);
    let glen = length(path);
    let mut best: Vec<(f32, &str)> = Vec::new();
    let mut ideal: Vec<Point> = Vec::with_capacity(20);
    for (w, score) in words {
        let b = w.as_bytes();
        if b.len() < 2 || !keys.near(b[0], start) || !keys.near(b[b.len() - 1], end) {
            continue;
        }
        ideal.clear();
        let mut prev = 0u8;
        for &c in b {
            if c != prev {
                let Some(k) = keys.get(c) else {
                    ideal.clear();
                    break;
                };
                ideal.push(k);
            }
            prev = c;
        }
        if ideal.len() < 2 {
            continue;
        }
        // Cheap reject before the point by point comparison.
        let ilen = length(&ideal);
        if (ilen - glen).abs() > keys.width * 3.0 {
            continue;
        }
        let shape = resample(&ideal);
        let sum: f32 = gesture.iter().zip(shape.iter()).map(|(a, b)| dist(*a, *b)).sum();
        let cost = sum / SAMPLES as f32 / keys.width;
        if cost > MAX_COST {
            continue;
        }
        let rank = cost - FREQ_WEIGHT * (score.max(1) as f32).ln();
        if best.iter().any(|x| x.1 == w) {
            continue;
        }
        let at = best.partition_point(|x| x.0 <= rank);
        if at < max {
            best.insert(at, (rank, w));
            best.truncate(max);
        }
    }
    best.into_iter().map(|x| x.1.to_string()).collect()
}

#[cfg(test)]
mod tests {
    use super::*;

    fn qwerty() -> Keys {
        let mut spec = String::new();
        for (row, (letters, off)) in [("qwertyuiop", 0.0), ("asdfghjkl", 0.5), ("zxcvbnm", 1.5)].iter().enumerate() {
            for (i, c) in letters.chars().enumerate() {
                spec.push_str(&format!("{c},{},{};", (i as f32 + off) * 100.0 + 50.0, row as f32 * 150.0 + 75.0));
            }
        }
        Keys::parse(&spec, 100.0)
    }

    fn trace(keys: &Keys, word: &str) -> Vec<Point> {
        let pts: Vec<Point> = word.bytes().map(|c| keys.get(c).unwrap()).collect();
        let mut out = Vec::new();
        for w in pts.windows(2) {
            for i in 0..8 {
                let t = i as f32 / 8.0;
                out.push((w[0].0 + (w[1].0 - w[0].0) * t + 9.0, w[0].1 + (w[1].1 - w[0].1) * t - 7.0));
            }
        }
        out.push(pts[pts.len() - 1]);
        out
    }

    const WORDS: [(&str, u32); 7] =
        [("halo", 500), ("hello", 400), ("hari", 800), ("makan", 700), ("main", 300), ("kamu", 900), ("saya", 990)];

    #[test]
    fn traced_words_come_first() {
        let k = qwerty();
        for (w, _) in WORDS {
            let got = decode(WORDS.iter().copied(), &k, &trace(&k, w), 3);
            assert_eq!(got.first().map(String::as_str), Some(w), "{got:?}");
        }
    }

    #[test]
    fn nonsense_and_short_paths_give_nothing() {
        let k = qwerty();
        assert!(decode(WORDS.iter().copied(), &k, &[(0.0, 0.0)], 3).is_empty());
        assert!(decode(WORDS.iter().copied(), &k, &trace(&k, "qp"), 3).is_empty());
        assert!(parse_path("x;1,2;3,4").len() == 2);
    }
}
