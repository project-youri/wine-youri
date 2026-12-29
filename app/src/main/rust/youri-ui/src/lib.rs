//! Screens of Youri Hub written in Rust, with the Material components of Slint. The first one is
//! About. RustScreen.kt writes what a screen needs (texts, colours of the theme) to a file of
//! "key=value" lines and starts the native activity, which runs in a process of its own.
slint::include_modules!();

#[cfg(target_os = "android")]
#[unsafe(no_mangle)]
fn android_main(app: slint::android::AndroidApp) {
    let file = app.internal_data_path().map(|folder| folder.join("rust-screen.txt"));
    slint::android::init(app).expect("Slint is set up once in a process");
    let data = file.and_then(|f| std::fs::read_to_string(f).ok()).unwrap_or_default();
    about(&data).and_then(|ui| ui.run()).expect("About screen");
}

/// The About screen filled from the lines of `data`.
pub fn about(data: &str) -> Result<About, slint::PlatformError> {
    let ui = About::new()?;
    let palette = ui.global::<MaterialPalette>();
    let mut schemes = palette.get_schemes();
    for (key, value) in data.lines().filter_map(|line| line.split_once('=')) {
        match key {
            "version" => ui.set_version(value.into()),
            "build" => ui.set_build(value.into()),
            "report" => ui.set_report_label(value.into()),
            "developed" => ui.set_developed_label(value.into()),
            "credits" => ui.set_credits_label(value.into()),
            "music" => ui.set_music_label(value.into()),
            "close" => ui.set_close_label(value.into()),
            _ => {
                if let Ok(argb) = u32::from_str_radix(value, 16) {
                    // the app has its own themes: light and dark of the library get the same colours
                    let colour = slint::Color::from_argb_encoded(argb);
                    for scheme in [&mut schemes.light, &mut schemes.dark] {
                        paint(scheme, key, colour);
                    }
                }
            }
        }
    }
    palette.set_schemes(schemes);
    #[cfg(target_os = "android")]
    ui.on_open(|url| {
        // without a browser there is nothing to open the link with
        let _ = webbrowser::open(&url);
    });
    ui.on_close(|| {
        let _ = slint::quit_event_loop();
    });
    Ok(ui)
}

fn paint(s: &mut MaterialScheme, key: &str, c: slint::Color) {
    match key {
        "primary" => s.primary = c,
        "outline" => s.outline = c,
        "outlineVariant" => s.outlineVariant = c,
        "onSurfaceVariant" => s.onSurfaceVariant = c,
        "onSurface" => (s.onSurface, s.onBackground) = (c, c),
        "surface" => (s.surface, s.background) = (c, c),
        "surfaceVariant" => (s.surfaceVariant, s.surfaceContainerHighest) = (c, c),
        _ => {}
    }
}
