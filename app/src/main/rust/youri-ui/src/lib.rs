//! Screens of Youri Hub written in Rust, with the Material components of Slint. RustScreen.kt writes
//! what a screen needs (texts, colours of the theme) to a file and starts the native activity, which
//! runs in a process of its own.
slint::include_modules!();

#[cfg(target_os = "android")]
mod android;
mod data;
mod device;
mod report;

use data::Data;

/// Asks the app for something and waits for the answer.
pub type Bridge = std::sync::Arc<dyn Fn(&str) -> String + Send + Sync>;

#[cfg(target_os = "android")]
#[unsafe(no_mangle)]
fn android_main(app: slint::android::AndroidApp) {
    let file = app.internal_data_path().map(|folder| folder.join("rust-screen.txt"));
    let inner = app.clone();
    slint::android::init(app).expect("Slint is set up once in a process");
    let text = file.and_then(|f| std::fs::read_to_string(f).ok()).unwrap_or_default();
    let data = Data(&text);
    let bridge: Bridge = std::sync::Arc::new(move |what: &str| {
        // the probe's own way of saying it failed
        android::request(&inner, what).unwrap_or_else(|failure| format!("error\t\t{failure}"))
    });
    let shown = match data.get("screen") {
        "device" => device::open(&data, bridge).and_then(|ui| ui.run()),
        _ => about(&data).and_then(|ui| ui.run()),
    };
    shown.expect("the screen");
}

fn about(data: &Data) -> Result<About, slint::PlatformError> {
    let ui = About::new()?;
    data.paint(&ui.global());
    ui.set_version(data.get("version").into());
    ui.set_build(data.get("build").into());
    ui.set_report_label(data.get("report").into());
    ui.set_developed_label(data.get("developed").into());
    ui.set_credits_label(data.get("credits").into());
    ui.set_music_label(data.get("music").into());
    ui.set_close_label(data.get("close").into());
    #[cfg(target_os = "android")]
    ui.on_open(|url| {
        // without a browser there is nothing to open the link with
        let _ = webbrowser::open(&url);
    });
    ui.on_leave(|| {
        let _ = slint::quit_event_loop();
    });
    Ok(ui)
}
