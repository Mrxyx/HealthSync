use std::fmt::Write;

use chrono::NaiveDate;
use serde_json::{Map, Value};

use crate::record::{ExportError, HealthRecord};

type Data = Map<String, Value>;

/// Renders one day as short, readable Markdown. It never contains coordinates.
///
/// The caller picks the records that belong to the day. The app counts a night's
/// sleep towards the day it ended on, and everything else towards the day it started.
#[uniffi::export]
pub fn render_day_summary(date: String, records: Vec<HealthRecord>) -> Result<String, ExportError> {
    let day =
        NaiveDate::parse_from_str(&date, "%Y-%m-%d").map_err(|_| ExportError::InvalidDate {
            value: date.clone(),
        })?;

    let mut records = records;
    records.sort_by_key(|r| r.start_ms);
    let parsed = records
        .iter()
        .map(|r| Ok((r, r.checked_data()?)))
        .collect::<Result<Vec<_>, ExportError>>()?;
    let of_kind = |kind: &'static str| parsed.iter().filter(move |(r, _)| r.kind == kind);

    let mut out = format!("# {}\n", day.format("%Y-%m-%d, %A"));

    if of_kind("sleep").next().is_some() {
        out.push_str("\n## Sleep\n\n");
        for (record, data) in of_kind("sleep") {
            write_sleep(&mut out, record, data)?;
        }
    }

    if let Some(steps) = of_kind("steps")
        .filter_map(|(_, d)| number(d, "count"))
        .reduce(|a, b| a + b)
    {
        let _ = write!(out, "\n## Steps\n\n- {steps:.0} steps\n");
    }

    if of_kind("exercise").next().is_some() {
        out.push_str("\n## Workouts\n\n");
        for (record, data) in of_kind("exercise") {
            write_workout(&mut out, record, data)?;
        }
    }

    write_heart_rate(&mut out, of_kind("heart_rate").map(|(_, d)| d));

    if parsed.is_empty() {
        out.push_str("\nNo records for this day.\n");
    }
    Ok(out)
}

fn write_sleep(out: &mut String, record: &HealthRecord, data: &Data) -> Result<(), ExportError> {
    let (start, end) = (record.start()?, record.end()?);
    let _ = write!(
        out,
        "- {} to {}, {}",
        start.format("%H:%M"),
        end.format("%H:%M"),
        duration(number(data, "duration_s").unwrap_or((end - start).num_seconds() as f64)),
    );
    if let Some(score) = number(data, "score") {
        let _ = write!(out, ", sleep score {score:.0}");
    }
    let stages: Vec<String> = ["deep", "rem", "light", "awake"]
        .iter()
        .filter_map(|stage| {
            number(data, &format!("{stage}_s")).map(|s| format!("{stage} {}", duration(s)))
        })
        .collect();
    if !stages.is_empty() {
        let _ = write!(out, " ({})", stages.join(", "));
    }
    out.push('\n');
    Ok(())
}

fn write_workout(out: &mut String, record: &HealthRecord, data: &Data) -> Result<(), ExportError> {
    let (start, end) = (record.start()?, record.end()?);
    let seconds = number(data, "duration_s").unwrap_or((end - start).num_seconds() as f64);
    let activity = data
        .get("type")
        .and_then(Value::as_str)
        .unwrap_or("workout")
        .replace('_', " ");
    let _ = write!(
        out,
        "- {} {activity}, {}",
        start.format("%H:%M"),
        duration(seconds)
    );

    // One line per workout, so a title with line breaks cannot break the list.
    if let Some(title) = data.get("title").and_then(Value::as_str) {
        let title = title.split_whitespace().collect::<Vec<_>>().join(" ");
        if !title.is_empty() {
            let _ = write!(out, " \"{title}\"");
        }
    }
    if let Some(metres) = number(data, "distance_m").filter(|m| *m > 0.0) {
        let _ = write!(out, ", {:.2} km", metres / 1000.0);
    }
    if let Some(kcal) = number(data, "calories_kcal").filter(|c| *c > 0.0) {
        let _ = write!(out, ", {kcal:.0} kcal");
    }
    match (number(data, "mean_hr_bpm"), number(data, "max_hr_bpm")) {
        (Some(mean), Some(max)) => {
            let _ = write!(out, ", heart rate {mean:.0} bpm average, {max:.0} max");
        }
        (Some(mean), None) => {
            let _ = write!(out, ", heart rate {mean:.0} bpm average");
        }
        _ => {}
    }
    out.push('\n');
    Ok(())
}

fn write_heart_rate<'a>(out: &mut String, records: impl Iterator<Item = &'a Data>) {
    let (mut low, mut high) = (f64::INFINITY, f64::NEG_INFINITY);
    let (mut total, mut count) = (0.0, 0.0);
    for data in records {
        let Some(mean) = number(data, "mean_bpm") else {
            continue;
        };
        let samples = number(data, "sample_count").unwrap_or(1.0).max(1.0);
        total += mean * samples;
        count += samples;
        low = low.min(number(data, "min_bpm").unwrap_or(mean));
        high = high.max(number(data, "max_bpm").unwrap_or(mean));
    }
    if count > 0.0 {
        let _ = write!(
            out,
            "\n## Heart rate\n\n- {low:.0} to {high:.0} bpm, {:.0} average of all measurements\n",
            total / count
        );
    }
}

fn number(data: &Data, field: &str) -> Option<f64> {
    data.get(field).and_then(Value::as_f64)
}

fn duration(seconds: f64) -> String {
    let minutes = (seconds / 60.0).round() as i64;
    match (minutes / 60, minutes % 60) {
        (0, m) => format!("{m} min"),
        (h, m) => format!("{h} h {m:02} min"),
    }
}
