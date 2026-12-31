//! Fullscreen fit: when the biggest visible window is smaller than the screen (a game running at
//! its own resolution) every window is drawn through X' = X * kx + ox, Y' = Y * ky + oy (in Wine
//! screen pixels).
use crate::fb::{Window, WIN_VISIBLE};

pub const OFF: i32 = 0;
pub const STRETCH: i32 = 2; // 1 keeps the aspect ratio (black bars)

#[derive(Clone, Copy, PartialEq, Debug)]
pub struct Fit {
    pub kx: f32,
    pub ky: f32,
    pub ox: f32,
    pub oy: f32,
}

impl Fit {
    pub const NONE: Fit = Fit { kx: 1.0, ky: 1.0, ox: 0.0, oy: 0.0 };

    pub fn of(mode: i32, screen: (f32, f32), windows: &[Window]) -> Fit {
        let (sw, sh) = screen;
        if mode == OFF {
            return Fit::NONE;
        }
        let area = |w: &Window| {
            let (vw, vh) = w.visible_size();
            u64::from(vw) * u64::from(vh)
        };
        let mut best: Option<&Window> = None;
        for w in windows {
            if w.state != WIN_VISIBLE || area(w) == 0 {
                continue;
            }
            if best.map_or(true, |b| area(w) > area(b)) {
                best = Some(w);
            }
        }
        let Some(best) = best else { return Fit::NONE };
        let (vw, vh) = best.visible_size();
        let (vw, vh) = (vw as f32, vh as f32);
        // a game window: big enough to be one, not the whole screen already
        if !(vw >= 320.0 && vh >= 200.0 && vw * vh >= 0.30 * sw * sh && (vw < sw - 1.0 || vh < sh - 1.0)) {
            return Fit::NONE;
        }
        let (kx, ky) = if mode == STRETCH {
            (sw / vw, sh / vh)
        } else {
            let k = if sw / vw < sh / vh { sw / vw } else { sh / vh };
            (k, k)
        };
        let (tw, th) = (vw * kx, vh * ky);
        Fit { kx, ky, ox: (sw - tw) / 2.0 - best.x as f32 * kx, oy: (sh - th) / 2.0 - best.y as f32 * ky }
    }

    /// Where a rectangle of Wine's screen ends up.
    pub fn apply(&self, x: i32, y: i32, w: f32, h: f32) -> (f32, f32, f32, f32) {
        let x0 = x as f32 * self.kx + self.ox;
        let y0 = y as f32 * self.ky + self.oy;
        (x0, y0, x0 + w * self.kx, y0 + h * self.ky)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn window(x: i32, y: i32, w: u32, h: u32) -> Window {
        Window { state: WIN_VISIBLE, x, y, w: w.next_multiple_of(128), h: h.next_multiple_of(128), vw: w, vh: h, ..Window::NONE }
    }

    fn near(a: (f32, f32, f32, f32), b: (f32, f32, f32, f32)) {
        let off = [a.0 - b.0, a.1 - b.1, a.2 - b.2, a.3 - b.3];
        assert!(off.iter().all(|d| d.abs() < 0.01), "{a:?} is not {b:?}");
    }

    #[test]
    fn small_game_fills_the_screen() {
        let screen = (1600.0, 720.0);
        let game = [window(0, 0, 1600, 720), window(160, 0, 1280, 720)];
        // the desktop itself is the biggest window: nothing to do
        assert_eq!(Fit::of(1, screen, &game), Fit::NONE);
        let alone = [window(100, 50, 800, 600)];
        let keep = Fit::of(1, screen, &alone);
        assert_eq!((keep.kx, keep.ky), (1.2, 1.2));
        near(keep.apply(100, 50, 800.0, 600.0), (320.0, 0.0, 1280.0, 720.0));
        let stretch = Fit::of(STRETCH, screen, &alone);
        near(stretch.apply(100, 50, 800.0, 600.0), (0.0, 0.0, 1600.0, 720.0));
        assert_eq!(Fit::of(OFF, screen, &alone), Fit::NONE);
    }

    #[test]
    fn dialogs_and_hidden_windows_are_left_alone() {
        let screen = (1600.0, 720.0);
        assert_eq!(Fit::of(1, screen, &[window(0, 0, 400, 300)]), Fit::NONE);
        let mut hidden = window(0, 0, 800, 600);
        hidden.state = 1;
        assert_eq!(Fit::of(1, screen, &[hidden]), Fit::NONE);
        assert_eq!(Fit::of(1, screen, &[]), Fit::NONE);
    }

    #[test]
    fn buffers_outside_the_arena_are_refused() {
        let mut w = window(0, 0, 64, 64);
        assert!(w.has_buffer());
        w.off = u32::MAX;
        assert!(!w.has_buffer());
        w.off = 0;
        w.w = u32::MAX;
        w.h = u32::MAX;
        assert!(!w.has_buffer());
    }
}
