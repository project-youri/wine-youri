//! What the Device Information screen shows, worked out from what the Vulkan probe answers.
//! Plain std only, so CI tests it with `rustc --test` without building the screens.
use std::collections::{BTreeMap, BTreeSet};

/// Kinds of rows, the numbers the list in device.slint draws them by.
pub const HEADING: i32 = 0;
pub const VALUE: i32 = 1;
pub const NOTE: i32 = 2;
pub const COPY: i32 = 3;
pub const COMPARE: i32 = 4;
pub const MUTED: i32 = 5;
pub const LINK: i32 = 6;

/// Colour of a value: 0 plain, 1 good, 2 bad.
pub fn tone(value: &str) -> i32 {
    match value {
        "Supported" | "Available" | "Sampled" => 1,
        "Unsupported" | "Unavailable" => 2,
        _ => 0,
    }
}

#[derive(Debug, Default, Clone, PartialEq)]
pub struct Row {
    pub kind: i32,
    pub name: String,
    pub a: String,
    pub b: String,
    pub tone_a: i32,
    pub tone_b: i32,
}

fn row(kind: i32, name: impl Into<String>) -> Row {
    Row { kind, name: name.into(), ..Row::default() }
}

fn pair(name: impl Into<String>, value: impl Into<String>) -> Row {
    let a = value.into();
    Row { tone_a: tone(&a), a, ..row(VALUE, name) }
}

/// What one driver reported: section name to (key, value) in the order given.
#[derive(Debug, Default)]
pub struct Report {
    pub driver: String,
    sections: BTreeMap<String, Vec<(String, String)>>,
    pub error: Option<String>,
}

impl Report {
    /// `reply` holds "section\tkey\tvalue" lines.
    pub fn parse(driver: &str, reply: &str, nothing: &str) -> Report {
        let mut report = Report { driver: driver.into(), ..Report::default() };
        for line in reply.lines() {
            let mut fields = line.splitn(3, '\t');
            let (Some(section), Some(key), Some(value)) = (fields.next(), fields.next(), fields.next()) else {
                continue;
            };
            if section == "error" {
                report.error = Some(value.into());
            } else {
                report.sections.entry(section.into()).or_default().push((key.into(), value.into()));
            }
        }
        if report.error.is_none() && report.sections.is_empty() {
            report.error = Some(nothing.into());
        }
        report
    }

    pub fn get(&self, section: &str) -> &[(String, String)] {
        self.sections.get(section).map_or(&[], Vec::as_slice)
    }

    fn map(&self, section: &str) -> BTreeMap<&str, &str> {
        self.get(section).iter().map(|(k, v)| (k.as_str(), v.as_str())).collect()
    }

    fn value(&self, section: &str, key: &str) -> Option<&str> {
        self.get(section).iter().find(|(k, _)| k == key).map(|(_, v)| v.as_str())
    }

    fn supported(&self, section: &str) -> usize {
        self.get(section).iter().filter(|(_, v)| v == "Supported").count()
    }
}

/// What the reader has chosen on the screen.
#[derive(Debug, Default)]
pub struct View<'a> {
    pub page: i32,
    pub tab: i32,
    pub query: &'a str,
    pub differences_only: bool,
}

/// The texts of the app by name, in the language it is set to.
pub type Texts<'a> = dyn Fn(&str) -> String + 'a;

const SECTIONS: [&str; 5] = ["overview", "feature", "extension", "limit", "format"];
const COMPARED: [&str; 5] = ["", "feature", "extension", "format", "limit"];
const CHECKS: [&str; 4] = ["storageBuffer16BitAccess", "descriptorIndexing", "timelineSemaphore", "dynamicRendering"];

fn matches(query: &str, fields: &[&str]) -> bool {
    let query = query.trim().to_lowercase();
    fields.iter().any(|field| field.to_lowercase().contains(&query))
}

/// The list of the screen. `a` and `b` are the drivers picked, `b` only when two are compared.
pub fn rows(view: &View, text: &Texts, a: Option<&Report>, b: Option<&Report>) -> Vec<Row> {
    match (view.page, a, b) {
        (0, _, _) => menu(text),
        (1, Some(a), _) => match &a.error {
            Some(error) => failure(text, error),
            None if view.tab == 0 => overview(text, a),
            None => list(view, text, a),
        },
        (2, Some(a), Some(b)) => match (&a.error, &b.error) {
            (None, None) => compare(view, text, a, b),
            (x, y) => failure(text, &[x.as_deref(), y.as_deref()].into_iter().flatten().collect::<Vec<_>>().join("; ")),
        },
        _ => Vec::new(),
    }
}

fn menu(text: &Texts) -> Vec<Row> {
    let link = |title: &str, about: &str, action| Row { a: text(about), tone_a: action, ..row(LINK, text(title)) };
    vec![
        row(HEADING, text("graphics_drivers")),
        link("information", "information_about", 1),
        link("compare", "compare_about", 2),
        link("tests", "tests_about", 3),
    ]
}

fn failure(text: &Texts, error: &str) -> Vec<Row> {
    vec![
        Row { tone_a: 2, ..row(HEADING, text("query_failed")) },
        row(NOTE, error),
        row(NOTE, text("try_system")),
    ]
}

fn warnings(report: &Report) -> impl Iterator<Item = Row> + '_ {
    report.get("warning").iter().map(|(_, v)| row(NOTE, v.as_str()))
}

fn overview(text: &Texts, report: &Report) -> Vec<Row> {
    let mut rows: Vec<Row> = warnings(report).collect();
    rows.push(row(HEADING, text("current_driver")));
    rows.extend(report.get("overview").iter().map(|(k, v)| pair(k.as_str(), v.as_str())));
    rows.push(pair("Driver", report.driver.as_str()));
    let source = if report.driver == "System" { text("android_system") } else { "Custom (AdrenoTools)".into() };
    rows.push(pair("Source", source));

    rows.push(row(HEADING, text("summary_title")));
    let count = |section| report.get(section).len();
    rows.push(pair(text("features"), format!("{} / {} supported", report.supported("feature"), count("feature"))));
    rows.push(pair(text("extensions"), format!("{} available", count("extension"))));
    rows.push(pair(text("limits"), format!("{} queried", count("limit"))));
    let formats = format!("{} / {}{}", report.supported("format"), count("format"), text("sampled"));
    rows.push(pair(text("formats"), formats));

    rows.push(row(HEADING, text("checks")));
    for check in CHECKS {
        let value = report.value("feature", check).map_or_else(|| text("not_queried"), str::to_string);
        rows.push(pair(check, value));
    }
    let swapchain = report.get("extension").iter().any(|(k, _)| k == "VK_KHR_swapchain");
    rows.push(pair("VK_KHR_swapchain", if swapchain { "Available".into() } else { text("not_reported") }));
    rows.push(row(NOTE, text("caveat")));
    rows.push(row(COPY, text("copy")));
    rows
}

fn list(view: &View, text: &Texts, report: &Report) -> Vec<Row> {
    let source = report.get(SECTIONS.get(view.tab as usize).copied().unwrap_or(""));
    let found: Vec<Row> = source
        .iter()
        .filter(|(k, v)| matches(view.query, &[k, v]))
        .map(|(k, v)| pair(k.as_str(), v.as_str()))
        .collect();
    let mut rows: Vec<Row> = if view.tab == 2 { warnings(report).collect() } else { Vec::new() };
    if view.tab == 4 {
        rows.push(row(NOTE, text("sampled_note")));
    }
    rows.push(row(MUTED, format!("{}{}{}{}", found.len(), text("of"), source.len(), text("entries"))));
    rows.extend(found);
    rows
}

/// Keys of a section whose values differ, a missing one counting as different.
fn changes(a: &Report, b: &Report, section: &str) -> usize {
    let (left, right) = (a.map(section), b.map(section));
    let keys: BTreeSet<_> = left.keys().chain(right.keys()).collect();
    keys.into_iter().filter(|key| left.get(*key) != right.get(*key)).count()
}

fn compare(view: &View, text: &Texts, a: &Report, b: &Report) -> Vec<Row> {
    let mut rows = vec![row(HEADING, text("summary"))];
    for (label, report) in [("A", a), ("B", b)] {
        let api = report.value("overview", "Vulkan API").unwrap_or("Unknown");
        let line = text("vk_ext").replace("{api}", api).replace("{ext}", &report.get("extension").len().to_string());
        rows.push(pair(format!("{label}  {}", report.driver), line));
    }
    let count = |name: &str, section| pair(name, changes(a, b, section).to_string());
    rows.extend([count("Features", "feature"), count("Extensions", "extension"), count("Formats", "format"), count("Limits", "limit")]);

    let selected = view.tab.clamp(0, 4) as usize;
    let only_changed = selected == 0 || view.differences_only;
    let sections = if selected == 0 { &COMPARED[1..] } else { &COMPARED[selected..=selected] };
    let missing = text("not_reported");
    let mut found = Vec::new();
    for section in sections {
        let (left, right) = (a.map(section), b.map(section));
        let keys: BTreeSet<&str> = left.keys().chain(right.keys()).copied().collect();
        for key in keys {
            if only_changed && left.get(key) == right.get(key) {
                continue;
            }
            let name = if selected == 0 { format!("{} • {key}", section.to_uppercase()) } else { key.to_string() };
            let x = left.get(key).map_or(missing.as_str(), |v| v);
            let y = right.get(key).map_or(missing.as_str(), |v| v);
            if matches(view.query, &[&name, x, y]) {
                found.push(Row { a: x.into(), b: y.into(), tone_a: tone(x), tone_b: tone(y), ..row(COMPARE, name) });
            }
        }
    }
    let kind = if only_changed { "differences" } else { "entries" };
    rows.push(row(MUTED, format!("{}{}", found.len(), text(kind))));
    if found.is_empty() {
        rows.push(row(NOTE, text("no_differences")));
    }
    rows.extend(found);
    rows
}

/// The text put on the clipboard.
pub fn export(text: &Texts, report: &Report) -> String {
    let mut out = format!("{}\n{}{}\n", text("export_title"), text("selected"), report.driver);
    if let Some(error) = &report.error {
        out += &format!("Error: {error}\n");
    }
    for (_, warning) in report.get("warning") {
        out += &format!("Warning: {warning}\n");
    }
    for section in SECTIONS {
        out += &format!("\n[{section}]\n");
        for (key, value) in report.get(section) {
            out += &format!("{key}: {value}\n");
        }
    }
    out + "\nReported capabilities, not features enabled in a running game.\n"
}

#[cfg(test)]
mod tests {
    use super::*;

    fn name(key: &str) -> String {
        match key {
            "vk_ext" => "Vk {api} • {ext} ext".into(),
            other => other.into(),
        }
    }

    fn driver(label: &str, reply: &str) -> Report {
        Report::parse(label, reply, "nothing")
    }

    const ONE: &str = "overview\tVulkan API\t1.3\nfeature\tdynamicRendering\tSupported\nfeature\tshaderInt64\tUnsupported\nextension\tVK_KHR_swapchain\tAvailable";
    const TWO: &str = "overview\tVulkan API\t1.1\nfeature\tdynamicRendering\tSupported\nfeature\tshaderInt64\tSupported\nbroken line";

    #[test]
    fn empty_and_failed_replies_are_errors() {
        assert_eq!(driver("x", "").error.as_deref(), Some("nothing"));
        assert_eq!(driver("x", "error\t\tboom").error.as_deref(), Some("boom"));
        assert!(driver("x", ONE).error.is_none());
    }

    #[test]
    fn list_filters_by_key_or_value() {
        let report = driver("x", ONE);
        let view = View { page: 1, tab: 1, query: " UNSUP ", ..View::default() };
        let rows = rows(&view, &name, Some(&report), None);
        assert_eq!(rows[0].name, "1of2entries");
        assert_eq!((rows[1].name.as_str(), rows[1].tone_a), ("shaderInt64", 2));
        assert_eq!(rows.len(), 2);
    }

    #[test]
    fn overview_counts_what_is_supported() {
        let report = driver("System", ONE);
        let rows = rows(&View { page: 1, ..View::default() }, &name, Some(&report), None);
        let value = |n: &str| rows.iter().find(|r| r.name == n).unwrap().a.clone();
        assert_eq!(value("features"), "1 / 2 supported");
        assert_eq!(value("Source"), "android_system");
        assert_eq!(value("timelineSemaphore"), "not_queried");
        assert_eq!(value("VK_KHR_swapchain"), "Available");
    }

    #[test]
    fn differences_include_what_only_one_side_has() {
        let (a, b) = (driver("A", ONE), driver("B", TWO));
        let view = View { page: 2, differences_only: true, ..View::default() };
        let rows = rows(&view, &name, Some(&a), Some(&b));
        assert_eq!(rows[1].a, "Vk 1.3 • 1 ext");
        let found: Vec<_> = rows.iter().filter(|r| r.kind == COMPARE).map(|r| (r.name.as_str(), r.b.as_str())).collect();
        assert_eq!(found, [("FEATURE • shaderInt64", "Supported"), ("EXTENSION • VK_KHR_swapchain", "not_reported")]);
    }

    #[test]
    fn all_entries_of_a_tab_when_not_only_changed() {
        let (a, b) = (driver("A", ONE), driver("B", TWO));
        let view = View { page: 2, tab: 1, ..View::default() };
        let rows = rows(&view, &name, Some(&a), Some(&b));
        assert_eq!(rows.iter().filter(|r| r.kind == COMPARE).count(), 2);
    }

    #[test]
    fn nothing_until_both_drivers_answered() {
        let a = driver("A", ONE);
        assert!(rows(&View { page: 2, ..View::default() }, &name, Some(&a), None).is_empty());
    }

    #[test]
    fn export_has_every_section() {
        let out = export(&name, &driver("x", ONE));
        for section in SECTIONS {
            assert!(out.contains(&format!("[{section}]")));
        }
        assert!(out.contains("dynamicRendering: Supported"));
    }
}
