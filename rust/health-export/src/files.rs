use std::fmt::Write;

use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};

use crate::record::{iso_local, iso_utc, ExportError, HealthRecord, SCHEMA_VERSION};

#[derive(Serialize)]
struct RecordLine<'a> {
    schema: u32,
    id: &'a str,
    kind: &'a str,
    source: &'a str,
    start: String,
    end: String,
    updated_at: String,
    data: Map<String, Value>,
}

/// Renders records as JSON Lines, one record per line, oldest first.
#[uniffi::export]
pub fn render_records(records: Vec<HealthRecord>) -> Result<String, ExportError> {
    let mut records = records;
    records.sort_by(|a, b| (a.start_ms, &a.id).cmp(&(b.start_ms, &b.id)));

    let mut out = String::new();
    for record in &records {
        let line = RecordLine {
            schema: SCHEMA_VERSION,
            id: &record.id,
            kind: &record.kind,
            source: &record.source,
            data: record.checked_data()?,
            start: iso_local(record.start()?),
            end: iso_local(record.end()?),
            updated_at: iso_utc(record.updated_ms)
                .ok_or_else(|| record.invalid("update time is out of range"))?,
        };
        let json = serde_json::to_string(&line).map_err(|e| record.invalid(e.to_string()))?;
        out.push_str(&json);
        out.push('\n');
    }
    Ok(out)
}

/// A table of measurements. The first column is always `t_ms`, the time in
/// milliseconds since 1970; a missing measurement is null.
#[derive(Deserialize)]
struct SampleTable {
    fields: Vec<String>,
    rows: Vec<Vec<Value>>,
}

impl SampleTable {
    fn parse(json: &str) -> Result<Self, ExportError> {
        let table: SampleTable = serde_json::from_str(json).map_err(|e| invalid(e.to_string()))?;
        if table.fields.first().map(String::as_str) != Some("t_ms") {
            return Err(invalid("the first field must be t_ms"));
        }
        if table.rows.iter().any(|row| row.len() != table.fields.len()) {
            return Err(invalid("a row does not have one value per field"));
        }
        Ok(table)
    }

    fn column(&self, name: &str) -> Option<usize> {
        self.fields.iter().position(|f| f == name)
    }
}

fn invalid(reason: impl Into<String>) -> ExportError {
    ExportError::InvalidSamples {
        reason: reason.into(),
    }
}

fn row_time(row: &[Value]) -> Result<String, ExportError> {
    row[0]
        .as_i64()
        .and_then(iso_utc)
        .ok_or_else(|| invalid("t_ms is not a valid time"))
}

/// Renders one or more sample tables as JSON Lines, one measurement per line.
/// Missing measurements are left out.
#[uniffi::export]
pub fn render_samples(tables_json: Vec<String>) -> Result<String, ExportError> {
    let mut out = String::new();
    for json in &tables_json {
        let table = SampleTable::parse(json)?;
        for row in &table.rows {
            let mut line = Map::new();
            line.insert("time".into(), row_time(row)?.into());
            for (field, value) in table.fields.iter().zip(row).skip(1) {
                if !value.is_null() {
                    line.insert(field.clone(), value.clone());
                }
            }
            out.push_str(&Value::Object(line).to_string());
            out.push('\n');
        }
    }
    Ok(out)
}

/// Renders a route table (`t_ms`, `latitude`, `longitude`, optional `altitude_m`) as GPX.
#[uniffi::export]
pub fn render_gpx(
    name: String,
    activity: String,
    route_json: String,
) -> Result<String, ExportError> {
    let table = SampleTable::parse(&route_json)?;
    let lat = table
        .column("latitude")
        .ok_or_else(|| invalid("no latitude field"))?;
    let lon = table
        .column("longitude")
        .ok_or_else(|| invalid("no longitude field"))?;
    let alt = table.column("altitude_m");

    let mut out = String::from(
        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n\
         <gpx version=\"1.1\" creator=\"HealthSync\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n\
         \x20 <trk>\n",
    );
    let _ = writeln!(out, "    <name>{}</name>", escape_xml(&name));
    let _ = writeln!(
        out,
        "    <type>{}</type>\n    <trkseg>",
        escape_xml(&activity)
    );
    for row in &table.rows {
        let (Some(lat), Some(lon)) = (row[lat].as_f64(), row[lon].as_f64()) else {
            return Err(invalid("a route point has no position"));
        };
        let _ = write!(out, "      <trkpt lat=\"{lat}\" lon=\"{lon}\">");
        if let Some(ele) = alt.and_then(|i| row[i].as_f64()) {
            let _ = write!(out, "<ele>{ele}</ele>");
        }
        let _ = writeln!(out, "<time>{}</time></trkpt>", row_time(row)?);
    }
    out.push_str("    </trkseg>\n  </trk>\n</gpx>\n");
    Ok(out)
}

fn escape_xml(text: &str) -> String {
    text.replace('&', "&amp;")
        .replace('<', "&lt;")
        .replace('>', "&gt;")
        .replace('"', "&quot;")
}
