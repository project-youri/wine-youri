//! What RustScreen.kt wrote for the screen: lines of "key=value". Colours of the theme are keys that
//! start with "colour.".
use crate::{MaterialPalette, MaterialScheme};
use std::collections::HashMap;

pub struct Data<'a>(pub &'a str);

impl Data<'_> {
    fn pairs(&self) -> impl Iterator<Item = (&str, &str)> {
        self.0.lines().filter_map(|line| line.split_once('='))
    }

    pub fn all<'s>(&'s self, key: &'s str) -> impl Iterator<Item = &'s str> + 's {
        self.pairs().filter(move |(k, _)| *k == key).map(|(_, v)| v)
    }

    pub fn get(&self, key: &str) -> &str {
        self.pairs().find(|(k, _)| *k == key).map_or("", |(_, v)| v)
    }

    pub fn number(&self, key: &str) -> i32 {
        self.get(key).parse().unwrap_or(0)
    }

    pub fn map(&self) -> HashMap<String, String> {
        self.pairs().map(|(k, v)| (k.to_string(), v.to_string())).collect()
    }

    /// The app has its own themes: light and dark of the library get the same colours.
    pub fn paint(&self, palette: &MaterialPalette) {
        let mut schemes = palette.get_schemes();
        for (key, value) in self.pairs() {
            let (Some(name), Ok(argb)) = (key.strip_prefix("colour."), u32::from_str_radix(value, 16)) else {
                continue;
            };
            let colour = slint::Color::from_argb_encoded(argb);
            for scheme in [&mut schemes.light, &mut schemes.dark] {
                paint(scheme, name, colour);
            }
        }
        palette.set_schemes(schemes);
    }
}

fn paint(s: &mut MaterialScheme, name: &str, c: slint::Color) {
    match name {
        "primary" => s.primary = c,
        "error" => s.error = c,
        "outline" => s.outline = c,
        "outlineVariant" => s.outlineVariant = c,
        "onSurfaceVariant" => s.onSurfaceVariant = c,
        "primaryContainer" => s.primaryContainer = c,
        "secondaryContainer" => s.secondaryContainer = c,
        "onSecondaryContainer" => s.onSecondaryContainer = c,
        "onSurface" => (s.onSurface, s.onBackground) = (c, c),
        "surface" => (s.surface, s.background, s.surfaceContainerLow) = (c, c, c),
        "surfaceVariant" => (s.surfaceVariant, s.surfaceContainer, s.surfaceContainerHighest) = (c, c, c),
        _ => {}
    }
}
