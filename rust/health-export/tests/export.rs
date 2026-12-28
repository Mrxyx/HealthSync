use health_export::*;
use serde_json::Value;

const HOUR: i64 = 3_600_000;
/// 2026-12-27T00:00:00+08:00
const MIDNIGHT: i64 = 1_798_300_800_000;

fn record(id: &str, kind: &str, start: i64, end: i64, data: &str) -> HealthRecord {
    HealthRecord {
        id: id.into(),
        kind: kind.into(),
        source: "samsung_health".into(),
        start_ms: start,
        end_ms: end,
        utc_offset_seconds: 8 * 3600,
        updated_ms: end,
        data_json: data.into(),
    }
}

fn run() -> HealthRecord {
    record(
        "samsung_health:run#0",
        "exercise",
        MIDNIGHT + 7 * HOUR,
        MIDNIGHT + 8 * HOUR,
        r#"{"type":"running","title":"Easy\nrun","duration_s":2520,"distance_m":7200.0,"calories_kcal":510.4,"mean_hr_bpm":148.0,"max_hr_bpm":171.0}"#,
    )
}

#[test]
fn records_are_one_json_object_per_line_oldest_first() {
    let steps = record(
        "samsung_health:steps:2026-12-27",
        "steps",
        MIDNIGHT,
        MIDNIGHT + 24 * HOUR,
        r#"{"count":9000}"#,
    );
    let text = render_records(vec![run(), steps]).unwrap();
    let lines: Vec<Value> = text
        .lines()
        .map(|l| serde_json::from_str(l).unwrap())
        .collect();

    assert_eq!(lines.len(), 2);
    assert_eq!(lines[0]["kind"], "steps");
    assert_eq!(lines[1]["schema"], 1);
    assert_eq!(lines[1]["start"], "2026-12-27T07:00:00+08:00");
    assert_eq!(lines[1]["updated_at"], "2026-12-27T00:00:00Z");
    assert_eq!(lines[1]["data"]["distance_m"], 7200.0);
}

#[test]
fn an_unknown_kind_is_exported_without_code_changes() {
    let meal = record(
        "me:1",
        "meal",
        MIDNIGHT,
        MIDNIGHT,
        r#"{"title":"Rice","energy_kcal":200}"#,
    );
    assert!(render_records(vec![meal.clone()])
        .unwrap()
        .contains(r#""kind":"meal""#));
    render_day_summary("2026-12-27".into(), vec![meal]).unwrap();
}

#[test]
fn bad_records_are_rejected_by_id() {
    let backwards = record("bad-1", "exercise", 10, 5, "{}");
    assert!(render_records(vec![backwards])
        .unwrap_err()
        .to_string()
        .contains("bad-1"));
    let not_object = record("bad-2", "exercise", 0, 5, "[1]");
    assert!(render_records(vec![not_object])
        .unwrap_err()
        .to_string()
        .contains("bad-2"));
}

#[test]
fn summary_covers_every_kind() {
    let sleep = record(
        "s",
        "sleep",
        MIDNIGHT - HOUR,
        MIDNIGHT + 6 * HOUR,
        r#"{"duration_s":25200,"score":82,"deep_s":3600,"rem_s":5400}"#,
    );
    let steps = record(
        "st",
        "steps",
        MIDNIGHT,
        MIDNIGHT + 24 * HOUR,
        r#"{"count":9000}"#,
    );
    let hr1 = record(
        "h1",
        "heart_rate",
        MIDNIGHT,
        MIDNIGHT + HOUR,
        r#"{"mean_bpm":60.0,"min_bpm":50.0,"max_bpm":70.0,"sample_count":3}"#,
    );
    let hr2 = record(
        "h2",
        "heart_rate",
        MIDNIGHT + HOUR,
        MIDNIGHT + 2 * HOUR,
        r#"{"mean_bpm":100.0,"sample_count":1}"#,
    );

    let text =
        render_day_summary("2026-12-27".into(), vec![run(), hr2, hr1, steps, sleep]).unwrap();
    assert_eq!(
        text,
        "# 2026-12-27, Sunday\n\
         \n## Sleep\n\n- 23:00 to 06:00, 7 h 00 min, sleep score 82 (deep 1 h 00 min, rem 1 h 30 min)\n\
         \n## Steps\n\n- 9000 steps\n\
         \n## Workouts\n\n- 07:00 running, 42 min \"Easy run\", 7.20 km, 510 kcal, heart rate 148 bpm average, 171 max\n\
         \n## Heart rate\n\n- 50 to 100 bpm, 70 average of all measurements\n"
    );
}

#[test]
fn summary_of_an_empty_day_says_so() {
    assert!(render_day_summary("2026-12-27".into(), vec![])
        .unwrap()
        .contains("No records"));
    assert!(render_day_summary("27/12/2026".into(), vec![]).is_err());
}

#[test]
fn samples_leave_out_missing_values_and_join_tables() {
    let a = r#"{"fields":["t_ms","heart_rate_bpm","cadence_per_min"],"rows":[[1798300800000,120.5,null]]}"#;
    let b = r#"{"fields":["t_ms","heart_rate_bpm"],"rows":[[1798300800500,121]]}"#;
    assert_eq!(
        render_samples(vec![a.into(), b.into()]).unwrap(),
        "{\"time\":\"2026-12-26T16:00:00Z\",\"heart_rate_bpm\":120.5}\n\
         {\"time\":\"2026-12-26T16:00:00.500Z\",\"heart_rate_bpm\":121}\n"
    );
}

#[test]
fn samples_with_a_short_row_are_rejected() {
    let bad = r#"{"fields":["t_ms","heart_rate_bpm"],"rows":[[1798300800000]]}"#;
    assert!(render_samples(vec![bad.into()]).is_err());
}

#[test]
fn gpx_escapes_names_and_keeps_altitude_optional() {
    let route = r#"{"fields":["t_ms","latitude","longitude","altitude_m"],"rows":[[1798300800000,31.2,121.5,4.5],[1798300801000,31.3,121.6,null]]}"#;
    let gpx = render_gpx("A & <B>".into(), "running".into(), route.into()).unwrap();
    assert!(gpx.contains("<name>A &amp; &lt;B&gt;</name>"));
    assert!(gpx.contains(
        "<trkpt lat=\"31.2\" lon=\"121.5\"><ele>4.5</ele><time>2026-12-26T16:00:00Z</time></trkpt>"
    ));
    assert!(gpx.contains("<trkpt lat=\"31.3\" lon=\"121.6\"><time>"));
}
