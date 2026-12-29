//! The string work of the host, free of system calls so that it is tested on the build machine.

/// A NUL terminated string in a fixed buffer; what does not fit is cut off.
#[derive(Clone, Copy)]
pub struct Buf<const N: usize> {
    data: [u8; N],
    len: usize,
}

impl<const N: usize> Buf<N> {
    pub const fn new() -> Self {
        Buf { data: [0; N], len: 0 }
    }

    pub fn of(parts: &[&[u8]]) -> Self {
        let mut b = Self::new();
        for p in parts {
            b.push(p);
        }
        b
    }

    pub fn push(&mut self, s: &[u8]) {
        let n = s.len().min(N - 1 - self.len);
        self.data[self.len..self.len + n].copy_from_slice(&s[..n]);
        self.len += n;
        self.data[self.len] = 0;
    }

    pub fn push_num(&mut self, v: i64) {
        let mut d = [0u8; 20];
        self.push(digits(&mut d, v.unsigned_abs(), 10, v < 0));
    }

    pub fn push_hex(&mut self, v: u64) {
        let mut d = [0u8; 20];
        self.push(b"0x");
        self.push(digits(&mut d, v, 16, false));
    }

    pub fn bytes(&self) -> &[u8] {
        &self.data[..self.len]
    }

    pub fn ptr(&self) -> *const core::ffi::c_char {
        self.data.as_ptr().cast()
    }

    pub fn mut_bytes(&mut self) -> &mut [u8] {
        &mut self.data[..]
    }
}

fn digits(d: &mut [u8; 20], mut v: u64, base: u64, minus: bool) -> &[u8] {
    let mut at = d.len();
    loop {
        at -= 1;
        d[at] = b"0123456789abcdef"[(v % base) as usize];
        v /= base;
        if v == 0 {
            break;
        }
    }
    if minus {
        at -= 1;
        d[at] = b'-';
    }
    &d[at..]
}

/// What C's isspace() takes for white space.
pub fn is_space(c: u8) -> bool {
    c == b' ' || (b'\t'..=b'\r').contains(&c)
}

/// Cuts a command line into words in place: every word gets a NUL at its end, double quotes keep
/// separators inside a word and are removed. `buf` must hold a NUL. Calls `word` with the offset
/// of each word, at most `max` times.
pub fn split(buf: &mut [u8], is_sep: impl Fn(u8) -> bool, max: usize, mut word: impl FnMut(usize)) {
    let mut p = 0;
    let mut count = 0;
    while buf[p] != 0 && count < max {
        while buf[p] != 0 && is_sep(buf[p]) {
            p += 1;
        }
        if buf[p] == 0 {
            break;
        }
        let mut out = p;
        let mut quoted = false;
        word(p);
        count += 1;
        while buf[p] != 0 && (quoted || !is_sep(buf[p])) {
            if buf[p] == b'"' {
                quoted = !quoted;
            } else {
                buf[out] = buf[p];
                out += 1;
            }
            p += 1;
        }
        let more = buf[p] != 0;
        buf[out] = 0;
        if more {
            p += 1;
        }
    }
}

/// The processor numbers of "0,1,6"; stops at the first thing that is not a number.
pub fn cpus(mut s: &[u8], mut cpu: impl FnMut(usize)) {
    loop {
        while s.first().is_some_and(|&c| is_space(c)) {
            s = &s[1..];
        }
        let n = s.iter().take_while(|c| c.is_ascii_digit()).count();
        if n == 0 {
            return;
        }
        let v = s[..n].iter().fold(0usize, |v, c| v.saturating_mul(10).saturating_add((c - b'0') as usize));
        cpu(v);
        s = &s[n..];
        if s.first() == Some(&b',') {
            s = &s[1..];
        }
    }
}

fn find(hay: &[u8], needle: &[u8]) -> Option<usize> {
    hay.windows(needle.len()).position(|w| w == needle)
}

/// Desktop mode: the first "AUTO" of the command becomes "<width>x<height>", because explorer's
/// desktop must be exactly as big as Wine's screen.
pub fn fill_auto<const N: usize>(cmd: &mut Buf<N>, w: i32, h: i32) {
    let Some(at) = find(cmd.bytes(), b"AUTO") else { return };
    let rest = Buf::<N>::of(&[&cmd.bytes()[at + 4..]]);
    cmd.len = at;
    cmd.push_num(w.into());
    cmd.push(b"x");
    cmd.push_num(h.into());
    cmd.push(rest.bytes());
}

/// The folder of the program a command starts with, when it is given as a full unix path.
pub fn working_dir(cmd: &[u8]) -> Option<&[u8]> {
    let (path, end) = match cmd.strip_prefix(b"\"") {
        Some(rest) => (rest, b'"'),
        None => (cmd, b' '),
    };
    let path = path.split(|&c| c == end).next().unwrap_or(path);
    let slash = path.iter().rposition(|&c| c == b'/')?;
    (path[0] == b'/' && slash != 0).then(|| &path[..slash])
}

/// The KEY=VALUE lines of `buf`, which ends in a NUL: cuts name and value in place and hands both
/// to `set` as C strings. Lines without a name are ignored.
pub fn settings(buf: &mut [u8], mut set: impl FnMut(*const u8, *const u8)) {
    let Some(last) = buf.len().checked_sub(1) else { return };
    let mut start = 0;
    while start < last {
        let mut end = start + buf[start..].iter().position(|&c| c == b'\n' || c == 0).unwrap_or(last - start);
        let next = end + 1;
        buf[end] = 0;
        if end > start && buf[end - 1] == b'\r' {
            end -= 1;
            buf[end] = 0;
        }
        if let Some(eq) = buf[start..end].iter().position(|&c| c == b'=').filter(|&eq| eq > 0) {
            buf[start + eq] = 0;
            set(buf[start..].as_ptr(), buf[start + eq + 1..].as_ptr());
        }
        start = next;
    }
}

/// `LD_LIBRARY_PATH` with Wine's own folder in front, or None when it is in there already.
pub fn with_wine_dir<const N: usize>(wine: &[u8], old: &[u8]) -> Option<Buf<N>> {
    if find(old, wine).is_some() {
        return None;
    }
    let colon: &[u8] = if old.is_empty() { b"" } else { b":" };
    Some(Buf::of(&[wine, colon, old]))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn words(cmd: &str, sep: fn(u8) -> bool, max: usize) -> Vec<String> {
        let mut buf = cmd.as_bytes().to_vec();
        buf.push(0);
        let mut at = Vec::new();
        split(&mut buf, sep, max, |o| at.push(o));
        at.iter()
            .map(|&o| String::from_utf8(buf[o..].split(|&c| c == 0).next().unwrap().to_vec()).unwrap())
            .collect()
    }

    #[test]
    fn splits_with_quotes() {
        assert_eq!(words(r#"  "/a b/x.exe"  -dx12	-log "#, is_space, 99), ["/a b/x.exe", "-dx12", "-log"]);
        assert_eq!(words(r#"a "" b"#, is_space, 99), ["a", "", "b"]);
        assert_eq!(words(r#"-p="c d" "open end"#, is_space, 99), ["-p=c d", "open end"]);
        assert_eq!(words("a b c", |c| c == b' ', 2), ["a", "b"]);
        assert!(words("   ", is_space, 99).is_empty());
    }

    #[test]
    fn cpu_list() {
        let mut got = Vec::new();
        cpus(b"0, 1,6,x,7", |c| got.push(c));
        assert_eq!(got, [0, 1, 6]);
        cpus(b"", |_| panic!("no processor in an empty list"));
    }

    #[test]
    fn desktop_size() {
        let mut b = Buf::<64>::of(&[b"explorer /desktop=shell,AUTO x.exe"]);
        fill_auto(&mut b, 1612, 720);
        assert_eq!(b.bytes(), b"explorer /desktop=shell,1612x720 x.exe");
        assert_eq!(b.data[b.len], 0);
    }

    #[test]
    fn folders() {
        assert_eq!(working_dir(b"/g/My Game/a.exe"), Some(&b"/g"[..])); // without quotes the path ends at the space
        assert_eq!(working_dir(b"\"/g/My Game/a.exe\" -x"), Some(&b"/g/My Game"[..]));
        assert_eq!(working_dir(b"/g/a.exe -x /y/z"), Some(&b"/g"[..]));
        assert_eq!(working_dir(b"/a.exe"), None);
        assert_eq!(working_dir(b"explorer /desktop"), None);
        assert_eq!(working_dir(b""), None);
    }

    #[test]
    fn setting_lines() {
        let mut buf = b"A=1\r\n\n=x\nno\nB=c=d\nE=\0".to_vec();
        let mut got = Vec::new();
        let text = |p: *const u8| unsafe { core::ffi::CStr::from_ptr(p.cast()).to_str().unwrap().to_string() };
        settings(&mut buf, |k, v| got.push((text(k), text(v))));
        let want = [("A", "1"), ("B", "c=d"), ("E", "")].map(|(k, v)| (k.to_string(), v.to_string()));
        assert_eq!(got, want);
    }

    #[test]
    fn library_path() {
        assert_eq!(with_wine_dir::<64>(b"/w", b"").unwrap().bytes(), b"/w");
        assert_eq!(with_wine_dir::<64>(b"/w", b"/z").unwrap().bytes(), b"/w:/z");
        assert!(with_wine_dir::<64>(b"/w", b"/z:/w").is_none());
    }

    #[test]
    fn cut_and_numbers() {
        let mut b = Buf::<8>::of(&[b"abc", b"defghij"]);
        assert_eq!(b.bytes(), b"abcdefg");
        let mut b = Buf::<8>::new();
        b.push_num(-20);
        b.push_hex(255);
        assert_eq!(b.bytes(), b"-200xff");
    }
}
