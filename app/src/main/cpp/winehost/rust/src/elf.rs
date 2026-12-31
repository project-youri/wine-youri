//! The names a 64-bit shared library exports, read from its ELF dynamic symbol table. Every offset
//! is checked, so a cut or damaged file gives fewer names and never a read outside of it.

fn bytes<const N: usize>(d: &[u8], at: u64) -> Option<[u8; N]> {
    let at = usize::try_from(at).ok()?;
    d.get(at..at.checked_add(N)?)?.try_into().ok()
}

fn u16_at(d: &[u8], at: u64) -> Option<u16> {
    bytes(d, at).map(u16::from_le_bytes)
}

fn u32_at(d: &[u8], at: u64) -> Option<u32> {
    bytes(d, at).map(u32::from_le_bytes)
}

fn u64_at(d: &[u8], at: u64) -> Option<u64> {
    bytes(d, at).map(u64::from_le_bytes)
}

/// Calls `name` for every symbol the file defines. False when it is not a 64-bit ELF file.
pub fn exports(d: &[u8], mut name: impl FnMut(&[u8])) -> bool {
    const DYNSYM: u32 = 11;
    const SECTION: u64 = 64;
    const SYMBOL: u64 = 24;

    if d.len() < 64 || &d[..4] != b"\x7fELF" || d[4] != 2 {
        return false;
    }
    let (Some(table), Some(count)) = (u64_at(d, 0x28), u16_at(d, 0x3c)) else { return true };
    let section = |i: u64| table.checked_add(i * SECTION);
    for i in 0..u64::from(count) {
        let Some(s) = section(i).filter(|&s| s <= d.len() as u64) else { break };
        if u32_at(d, s + 4) != Some(DYNSYM) {
            continue;
        }
        let (Some(at), Some(size), Some(link)) = (u64_at(d, s + 24), u64_at(d, s + 32), u32_at(d, s + 40)) else {
            continue;
        };
        let Some(strings) = section(link.into())
            .filter(|&s| s <= d.len() as u64)
            .and_then(|s| u64_at(d, s + 24))
            .and_then(|o| usize::try_from(o).ok())
            .and_then(|o| d.get(o..))
        else {
            continue;
        };
        // no more symbols than the rest of the file can hold, whatever the section says
        let held = (d.len() as u64).saturating_sub(at);
        for k in 0..size.min(held) / SYMBOL {
            let sym = at + k * SYMBOL;
            let (Some(off), Some(defined_in)) = (u32_at(d, sym), u16_at(d, sym + 6)) else { break };
            if defined_in == 0 || off == 0 {
                continue;
            }
            if let Some(rest) = strings.get(off as usize..) {
                if let Some(end) = rest.iter().position(|&c| c == 0) {
                    name(&rest[..end]);
                }
            }
        }
    }
    true
}

#[cfg(test)]
mod tests {
    use super::*;

    /// A file with a header, three sections (none, symbols, strings), the symbols and their names.
    fn library(symbols: &[(&str, u16)]) -> Vec<u8> {
        let mut strings = vec![0u8];
        let mut table = vec![0u8; 24];
        for (name, section) in symbols {
            let mut s = [0u8; 24];
            s[..4].copy_from_slice(&(strings.len() as u32).to_le_bytes());
            s[6..8].copy_from_slice(&section.to_le_bytes());
            table.extend_from_slice(&s);
            strings.extend_from_slice(name.as_bytes());
            strings.push(0);
        }
        let (sym_at, str_at) = (64 + 3 * 64, 64 + 3 * 64 + table.len());
        let mut d = vec![0u8; 64 + 3 * 64];
        d[..5].copy_from_slice(b"\x7fELF\x02");
        d[0x28..0x30].copy_from_slice(&64u64.to_le_bytes());
        d[0x3c..0x3e].copy_from_slice(&3u16.to_le_bytes());
        let mut header = |i: usize, kind: u32, at: usize, size: usize, link: u32| {
            let s = 64 + i * 64;
            d[s + 4..s + 8].copy_from_slice(&kind.to_le_bytes());
            d[s + 24..s + 32].copy_from_slice(&(at as u64).to_le_bytes());
            d[s + 32..s + 40].copy_from_slice(&(size as u64).to_le_bytes());
            d[s + 40..s + 44].copy_from_slice(&link.to_le_bytes());
        };
        header(1, 11, sym_at, table.len(), 2);
        header(2, 3, str_at, strings.len(), 0);
        d.extend_from_slice(&table);
        d.extend_from_slice(&strings);
        d
    }

    fn names(d: &[u8]) -> (bool, Vec<String>) {
        let mut got = Vec::new();
        let elf = exports(d, |n| got.push(String::from_utf8_lossy(n).into_owned()));
        (elf, got)
    }

    #[test]
    fn defined_symbols_only() {
        let d = library(&[("vkCreateInstance", 7), ("memcpy", 0), ("vk_icdGetInstanceProcAddr", 7)]);
        assert_eq!(names(&d), (true, vec!["vkCreateInstance".into(), "vk_icdGetInstanceProcAddr".into()]));
    }

    #[test]
    fn not_a_library() {
        assert_eq!(names(b"").0, false);
        assert_eq!(names(&[0u8; 100]).0, false);
    }

    #[test]
    fn damaged_files_stay_inside() {
        let good = library(&[("vkA", 1), ("vkB", 1)]);
        for cut in 0..good.len() {
            names(&good[..cut]);
        }
        for at in 5..good.len() {
            for value in [0xff, 0x7f, 0x01] {
                let mut d = good.clone();
                d[at] = value;
                names(&d);
            }
        }
        let mut huge = good.clone();
        huge[0x28..0x30].copy_from_slice(&u64::MAX.to_le_bytes());
        assert_eq!(names(&huge), (true, Vec::new()));
    }
}
