use chrono::{DateTime, FixedOffset, SecondsFormat, TimeZone, Utc};
use serde_json::{Map, Value};

/// Version of the record format. Raise it when an existing field changes meaning.
pub const SCHEMA_VERSION: u32 = 1;

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum ExportError {
    #[error("record {id}: {reason}")]
    InvalidRecord { id: String, reason: String },
    #[error("sample data: {reason}")]
    InvalidSamples { reason: String },
    #[error("{value} is not a date in the form YYYY-MM-DD")]
    InvalidDate { value: String },
}

/// One thing that happened, whatever part of life it comes from.
/// Only `data_json` differs between kinds.
#[derive(Debug, Clone, uniffi::Record)]
pub struct HealthRecord {
    pub id: String,
    pub kind: String,
    pub source: String,
    pub start_ms: i64,
    pub end_ms: i64,
    pub utc_offset_seconds: i32,
    pub updated_ms: i64,
    /// A JSON object. Units belong in the field names.
    pub data_json: String,
}

impl HealthRecord {
    pub(crate) fn invalid(&self, reason: impl Into<String>) -> ExportError {
        ExportError::InvalidRecord {
            id: self.id.clone(),
            reason: reason.into(),
        }
    }

    fn local(&self, ms: i64) -> Result<DateTime<FixedOffset>, ExportError> {
        let offset = FixedOffset::east_opt(self.utc_offset_seconds)
            .ok_or_else(|| self.invalid("time zone offset is out of range"))?;
        offset
            .timestamp_millis_opt(ms)
            .single()
            .ok_or_else(|| self.invalid("time is out of range"))
    }

    pub(crate) fn start(&self) -> Result<DateTime<FixedOffset>, ExportError> {
        self.local(self.start_ms)
    }

    pub(crate) fn end(&self) -> Result<DateTime<FixedOffset>, ExportError> {
        self.local(self.end_ms)
    }

    /// Checks the record and returns its parsed `data`.
    pub(crate) fn checked_data(&self) -> Result<Map<String, Value>, ExportError> {
        if self.id.is_empty() || self.kind.is_empty() || self.source.is_empty() {
            return Err(self.invalid("id, kind and source must not be empty"));
        }
        if self.end_ms < self.start_ms {
            return Err(self.invalid("ends before it starts"));
        }
        match serde_json::from_str(&self.data_json) {
            Ok(Value::Object(map)) => Ok(map),
            Ok(_) => Err(self.invalid("data is not a JSON object")),
            Err(e) => Err(self.invalid(format!("data is not valid JSON: {e}"))),
        }
    }
}

pub(crate) fn iso_local(time: DateTime<FixedOffset>) -> String {
    time.to_rfc3339_opts(SecondsFormat::Secs, false)
}

pub(crate) fn iso_utc(ms: i64) -> Option<String> {
    Utc.timestamp_millis_opt(ms)
        .single()
        .map(|t| t.to_rfc3339_opts(SecondsFormat::AutoSi, true))
}
