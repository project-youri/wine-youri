//! Device Information: keeps the reports of the drivers and fills the list of the screen.
//! Probing a driver takes a while, so it happens on a thread of its own.
use crate::report::{self, Report, View};
use crate::{Bridge, Data, DeviceInfo, Labels, Row};
use slint::{ComponentHandle, ModelRc, VecModel};
use std::collections::{HashMap, HashSet};
use std::sync::{Arc, Mutex};

#[derive(Default)]
struct State {
    reports: HashMap<String, Arc<Report>>,
    asked: HashSet<String>,
}

struct Screen {
    drivers: Vec<String>,
    texts: HashMap<String, String>,
    bridge: Bridge,
    state: Mutex<State>,
}

impl Screen {
    fn text(&self, key: &str) -> String {
        self.texts.get(key).cloned().unwrap_or_else(|| key.into())
    }

    fn picked(&self, index: i32) -> String {
        self.drivers.get(index as usize).cloned().unwrap_or_else(|| "System".into())
    }

    fn report(&self, index: i32) -> Option<Arc<Report>> {
        self.state.lock().unwrap().reports.get(&self.picked(index)).cloned()
    }

    fn ask(self: &Arc<Self>, ui: &DeviceInfo, driver: String) {
        {
            let mut state = self.state.lock().unwrap();
            if state.reports.contains_key(&driver) || !state.asked.insert(driver.clone()) {
                return;
            }
        }
        let (screen, ui) = (self.clone(), ui.as_weak());
        std::thread::spawn(move || {
            let reply = (screen.bridge)(&format!("driver:{driver}"));
            let report = Report::parse(&driver, &reply, &screen.text("nothing"));
            let _ = slint::invoke_from_event_loop(move || {
                let mut state = screen.state.lock().unwrap();
                state.asked.remove(&driver);
                state.reports.insert(driver, Arc::new(report));
                drop(state);
                if let Some(ui) = ui.upgrade() {
                    screen.update(&ui);
                }
            });
        });
    }

    fn update(self: &Arc<Self>, ui: &DeviceInfo) {
        let page = ui.get_page();
        let (first, second) = (ui.get_driver_a(), ui.get_driver_b());
        if page > 0 {
            self.ask(ui, self.picked(first));
        }
        if page == 2 {
            self.ask(ui, self.picked(second));
        }
        let a = self.report(first).filter(|_| page > 0);
        let b = self.report(second).filter(|_| page == 2);
        let loading = page > 0 && a.is_none() || page == 2 && b.is_none();
        let fine = |r: &Option<Arc<Report>>| r.as_ref().is_some_and(|r| r.error.is_none());
        ui.set_loading(loading);
        ui.set_ready(fine(&a) && (page != 2 || fine(&b)));

        let query = ui.get_query();
        let view = View { page, tab: ui.get_tab(), query: &query, differences_only: ui.get_differences() };
        let rows: Vec<Row> = report::rows(&view, &|key| self.text(key), a.as_deref(), b.as_deref())
            .into_iter()
            .map(|r| Row {
                kind: r.kind,
                name: r.name.into(),
                a: r.a.into(),
                b: r.b.into(),
                tone_a: r.tone_a,
                tone_b: r.tone_b,
            })
            .collect();
        ui.set_rows(ModelRc::new(VecModel::from(rows)));
    }
}

pub fn open(data: &Data, bridge: Bridge) -> Result<DeviceInfo, slint::PlatformError> {
    let ui = DeviceInfo::new()?;
    data.paint(&ui.global());
    let (mut drivers, mut names) = (Vec::new(), Vec::new());
    for line in data.all("installed") {
        let (id, label) = line.split_once('\t').unwrap_or((line, line));
        drivers.push(id.to_string());
        names.push(slint::SharedString::from(label));
    }
    let items: Vec<_> = names
        .iter()
        .map(|text| crate::MenuItem { text: text.clone(), enabled: true, ..Default::default() })
        .collect();
    ui.set_drivers(ModelRc::new(VecModel::from(items)));
    ui.set_driver_names(ModelRc::new(VecModel::from(names)));
    ui.set_driver_b(if drivers.len() > 1 { 1 } else { 0 });

    let screen = Arc::new(Screen { drivers, texts: data.map(), bridge, state: Mutex::default() });
    let t = |key| slint::SharedString::from(screen.text(key));
    ui.set_labels(Labels {
        labs: t("labs"),
        experimental: t("experimental"),
        information: t("information"),
        compare: t("compare"),
        selected: t("selected"),
        driver: t("driver_word"),
        driver_a: t("driver_a"),
        driver_b: t("driver_b"),
        search: t("search"),
        search_compare: t("search_compare"),
        changed: t("changed"),
    });
    // where to start, for the test on the emulator
    ui.set_page(data.number("page"));
    ui.set_tab(data.number("tab"));

    macro_rules! on {
        ($callback:ident, $ui:ident, $screen:ident, $body:block) => {{
            let (weak, $screen) = (ui.as_weak(), screen.clone());
            ui.$callback(move || {
                if let Some($ui) = weak.upgrade() $body
            });
        }};
    }
    on!(on_update, ui, screen, { screen.update(&ui) });
    on!(on_refresh, ui, screen, {
        let picked = [screen.picked(ui.get_driver_a()), screen.picked(ui.get_driver_b())];
        screen.state.lock().unwrap().reports.retain(|driver, _| !picked.contains(driver));
        screen.update(&ui);
    });
    on!(on_copy, ui, screen, {
        if let Some(report) = screen.report(ui.get_driver_a()) {
            (screen.bridge)(&format!("copy:{}", report::export(&|key| screen.text(key), &report)));
        }
    });
    let bridge = screen.bridge.clone();
    ui.on_gpu_tests(move || {
        bridge("gputests");
    });
    ui.on_leave(|| {
        let _ = slint::quit_event_loop();
    });
    screen.update(&ui);
    Ok(ui)
}
