use std::collections::HashMap;

/// Exact port of Python's `difflib.SequenceMatcher(None, a, b).ratio()` over Unicode scalar values.
pub struct SequenceMatcher;

impl SequenceMatcher {
    pub fn ratio(a: &str, b: &str) -> f64 {
        let ca: Vec<u32> = a.chars().map(|c| c as u32).collect();
        let cb: Vec<u32> = b.chars().map(|c| c as u32).collect();
        let len = ca.len() + cb.len();
        if len == 0 {
            return 1.0;
        }
        let matches = Self::matching_count(&ca, &cb);
        (2.0 * matches as f64) / (len as f64)
    }

    fn matching_count(a: &[u32], b: &[u32]) -> usize {
        let mut b2j: HashMap<u32, Vec<usize>> = HashMap::with_capacity(b.len());
        for (i, &ch) in b.iter().enumerate() {
            b2j.entry(ch).or_default().push(i);
        }
        let n = b.len();
        if n >= 200 {
            let ntest = n / 100 + 1;
            b2j.retain(|_, v| v.len() <= ntest);
        }

        let mut total = 0usize;
        let mut stack: Vec<(usize, usize, usize, usize)> = Vec::with_capacity(16);
        stack.push((0, a.len(), 0, b.len()));

        while let Some((alo, ahi, blo, bhi)) = stack.pop() {
            let (i, j, k) = Self::find_longest_match(a, b, &b2j, alo, ahi, blo, bhi);
            if k > 0 {
                total += k;
                if alo < i && blo < j {
                    stack.push((alo, i, blo, j));
                }
                if i + k < ahi && j + k < bhi {
                    stack.push((i + k, ahi, j + k, bhi));
                }
            }
        }
        total
    }

    fn find_longest_match(
        a: &[u32],
        b: &[u32],
        b2j: &HashMap<u32, Vec<usize>>,
        alo: usize,
        ahi: usize,
        blo: usize,
        bhi: usize,
    ) -> (usize, usize, usize) {
        let mut besti = alo;
        let mut bestj = blo;
        let mut bestsize = 0usize;
        let mut j2len: HashMap<usize, usize> = HashMap::new();

        for i in alo..ahi {
            let mut newj2len: HashMap<usize, usize> = HashMap::new();
            if let Some(indices) = b2j.get(&a[i]) {
                for &j in indices {
                    if j < blo {
                        continue;
                    }
                    if j >= bhi {
                        break;
                    }
                    let k = if j > 0 { *j2len.get(&(j - 1)).unwrap_or(&0) } else { 0 } + 1;
                    newj2len.insert(j, k);
                    if k > bestsize {
                        besti = i + 1 - k;
                        bestj = j + 1 - k;
                        bestsize = k;
                    }
                }
            }
            j2len = newj2len;
        }

        while besti > alo && bestj > blo && a[besti - 1] == b[bestj - 1] {
            besti -= 1;
            bestj -= 1;
            bestsize += 1;
        }
        while besti + bestsize < ahi
            && bestj + bestsize < bhi
            && a[besti + bestsize] == b[bestj + bestsize]
        {
            bestsize += 1;
        }
        (besti, bestj, bestsize)
    }
}
