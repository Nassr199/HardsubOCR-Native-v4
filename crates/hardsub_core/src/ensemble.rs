use std::collections::HashMap;

pub struct Ensemble;

impl Ensemble {
    pub fn same_subtitle(a_start: i64, a_end: i64, b_start: i64, b_end: i64, min_share: f64) -> bool {
        let ov = a_end.min(b_end) - a_start.max(b_start);
        if ov <= 0 {
            return false;
        }
        let shorter = (a_end - a_start).min(b_end - b_start).max(1) as f64;
        (ov as f64) >= shorter * min_share
    }

    pub fn fuse(engines: &[Vec<(i64, i64)>]) -> Vec<(usize, usize)> {
        let mut kept: Vec<(i64, i64)> = Vec::new();
        let mut out: Vec<(usize, usize)> = Vec::new();
        for (e, list) in engines.iter().enumerate() {
            for (i, &s) in list.iter().enumerate() {
                if e > 0 && kept.iter().any(|k| Self::same_subtitle(k.0, k.1, s.0, s.1, 0.30)) {
                    continue;
                }
                kept.push(s);
                out.push((e, i));
            }
        }
        out.sort_by_key(|&(e, i)| engines[e][i].0);
        out
    }

    /// Frame-level voting across multiple engines: returns `[start, end, best_engine, best_index]`.
    pub fn fuse_frames(engines: &[Vec<[i32; 2]>], min_frames: i32, tol: i32) -> Vec<[i32; 4]> {
        let Some(t0) = engines.iter().flatten().map(|s| s[0]).min() else {
            return Vec::new();
        };
        let t1 = engines.iter().flatten().map(|s| s[1]).max().unwrap_or(t0);
        let n = (t1 - t0 + 1) as usize;
        let e = engines.len();

        let mut label = vec![vec![-1i32; n]; e];
        let mut mark = vec![vec![false; n + 1]; e];

        for k in 0..e {
            for (i, s) in engines[k].iter().enumerate() {
                for f in s[0]..s[1] {
                    label[k][(f - t0) as usize] = i as i32;
                }
                mark[k][(s[0] - t0) as usize] = true;
                mark[k][(s[1] - t0) as usize] = true;
            }
        }

        let present: Vec<bool> = (0..n).map(|f| (0..e).any(|k| label[k][f] >= 0)).collect();
        let mut cut = vec![false; n + 1];
        let tol_u = tol.max(0) as usize;

        for f in 0..=n {
            let mut votes = 0usize;
            let mut seeing = 0usize;
            let lo = f.saturating_sub(tol_u);
            let hi = (f + tol_u).min(n);
            for k in 0..e {
                if (lo..=hi).any(|g| mark[k][g]) {
                    votes += 1;
                }
                let hi_lbl = (f + tol_u + 1).min(n);
                if (lo..hi_lbl).any(|g| label[k][g] >= 0) {
                    seeing += 1;
                }
            }
            cut[f] = votes >= seeing.max(1).min(2);
        }

        let mut bounds = vec![0usize, n];
        let mut f = 0usize;
        while f <= n {
            if !cut[f] {
                f += 1;
                continue;
            }
            let mut g = f;
            while g + 1 <= n && cut[g + 1] {
                g += 1;
            }
            bounds.push((f + g) / 2);
            f = g + 1;
        }
        bounds.sort_unstable();
        bounds.dedup();

        let mut out = Vec::new();
        for w in bounds.windows(2) {
            let mut x = w[0];
            let z = w[1];
            while x < z {
                while x < z && !present[x] {
                    x += 1;
                }
                if x >= z {
                    break;
                }
                let mut y = x;
                while y < z && present[y] {
                    y += 1;
                }
                if (y - x) as i32 >= min_frames {
                    let mut best_e = -1i32;
                    let mut best_i = -1i32;
                    let mut best_ov = 0usize;
                    for k in 0..e {
                        let mut cnt: HashMap<i32, usize> = HashMap::new();
                        for q in x..y {
                            if label[k][q] >= 0 {
                                *cnt.entry(label[k][q]).or_insert(0) += 1;
                            }
                        }
                        for (idx, c) in cnt {
                            if c > best_ov {
                                best_ov = c;
                                best_e = k as i32;
                                best_i = idx;
                            }
                        }
                    }
                    out.push([x as i32 + t0, y as i32 + t0, best_e, best_i]);
                }
                x = y;
            }
        }
        out
    }
}
