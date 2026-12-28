//! Turns stored health records into files that people, scripts and AI tools can read.
//!
//! The library does no I/O. It takes records and returns file contents, so the same
//! code can run inside the Android app and, later, on a server.

mod files;
mod record;
mod summary;

pub use files::{render_gpx, render_records, render_samples};
pub use record::{ExportError, HealthRecord};
pub use summary::render_day_summary;

uniffi::setup_scaffolding!();
