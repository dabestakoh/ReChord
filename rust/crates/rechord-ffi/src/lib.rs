use std::collections::{HashMap, HashSet};
use std::path::Path;
use std::sync::{Arc, Mutex};

use jni::objects::{JByteBuffer, JClass};
use jni::sys::{jboolean, jfloat, jint, JNI_FALSE, JNI_TRUE};
use jni::JNIEnv;
use rechord_download::cmaf_mux::CmafFlacAssembler;
use rechord_download::dash::DashPlan;
use rechord_download::mp4_boxes::{Mp4Box, Mp4Sample};
use rechord_download::path_template::{
    TemplateMetadata, TemplateValidationError, TemplateValidationWarning,
};
use rechord_library::duplicate::{DuplicateCandidateInput, DuplicateGroupResult};
use rechord_library::{FileRevision, ScannedAudioFile};
use rechord_store::stats::{
    RankedNameResult, RankedTrackResult, ReplayAggregate, ReplayMonthTopResult,
    ReplayYearAggregate,
};
use rechord_store::{
    KvBlobEntry, KvWriteOp, LocalIndexMeta, LocalRejectedRecord, LocalTrackRecord,
    PeerDeviceRecord, PlayHistoryEntry, ReChordStore, TrackSortOrder,
};
use rechord_tags::art::ExtractedPicture;
use rechord_tags::playlist::{ParsedPlaylist, PlaylistEntry};
use rechord_tags::range_reader::RangeReader;
use rechord_tags::{CoverArtSpec, EditableTags, ExtraTagPayload, FastTags, TagError};
use thiserror::Error;

mod dsp_jni;

uniffi::setup_scaffolding!();

#[derive(Debug, Error, uniffi::Error)]
pub enum ReChordFfiError {
    #[error("store error: {msg}")]
    Store { msg: String },
    #[error("tag error: {msg}")]
    Tag { msg: String },
    #[error("download error: {msg}")]
    Download { msg: String },
    #[error("io error: {msg}")]
    Io { msg: String },
}

impl From<rechord_store::StoreError> for ReChordFfiError {
    fn from(err: rechord_store::StoreError) -> Self {
        Self::Store {
            msg: err.to_string(),
        }
    }
}

impl From<rechord_tags::TagError> for ReChordFfiError {
    fn from(err: rechord_tags::TagError) -> Self {
        Self::Tag {
            msg: err.to_string(),
        }
    }
}

impl From<rechord_download::DownloadError> for ReChordFfiError {
    fn from(err: rechord_download::DownloadError) -> Self {
        match err {
            rechord_download::DownloadError::Io(io_err) => Self::Io {
                msg: io_err.to_string(),
            },
            rechord_download::DownloadError::Invalid(msg) => Self::Download { msg },
        }
    }
}

impl From<uniffi::UnexpectedUniFFICallbackError> for ReChordFfiError {
    fn from(err: uniffi::UnexpectedUniFFICallbackError) -> Self {
        Self::Io {
            msg: err.to_string(),
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiMigrationReport {
    pub migrated_files: u32,
    pub skipped_files: u32,
    pub failed_files: u32,
    pub cleaned_backups: u32,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiLocalTrackRecord {
    pub stable_key: String,
    pub source_key: String,
    pub title: String,
    pub artist: String,
    pub album: String,
    pub album_artist: String,
    pub genre: String,
    pub year: Option<i32>,
    pub release_date_key: Option<i32>,
    pub duration_ms: i64,
    pub sample_rate_hz: Option<i32>,
    pub bits_per_sample: Option<i32>,
    pub date_added_sec: Option<i64>,
    pub last_modified_ms: i64,
    pub size_bytes: i64,
    pub folder_path: String,
    pub cover_signature: String,
    pub artwork_revision: i32,
    pub tag_schema_version: i32,
    pub song_json: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiLocalRejectedRecord {
    pub file_key: String,
    pub modified_ms: i64,
    pub size_bytes: i64,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiLocalIndexMeta {
    pub source_key: String,
    pub media_store_signature: Option<String>,
    pub cue_signature: String,
    pub cue_expansion_json: Option<String>,
    pub updated_at_ms: i64,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiLocalLibrarySnapshot {
    pub meta: FfiLocalIndexMeta,
    pub tracks: Vec<FfiLocalTrackRecord>,
    pub rejected: Vec<FfiLocalRejectedRecord>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiPlayHistoryEntry {
    pub track_key: String,
    pub play_count: i64,
    pub last_played_ms: i64,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiKvBlobEntry {
    pub item_key: String,
    pub payload_json: String,
    pub updated_at_ms: i64,
    pub last_accessed_ms: i64,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiKvWriteOp {
    pub item_key: String,
    pub payload_json: Option<String>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiPeerMonthEntry {
    pub month: String,
    pub md5: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiPeerDeviceRecord {
    pub device_id: String,
    pub name: String,
    pub updated_at_ms: i64,
    pub months: Vec<FfiPeerMonthEntry>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiListeningBucketPair {
    pub month: String,
    pub payload_json: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiRankedTrackResult {
    pub id: String,
    pub title: String,
    pub artist: String,
    pub album: Option<String>,
    pub album_id: Option<String>,
    pub artist_id: Option<String>,
    pub art: Option<String>,
    pub ms: i64,
    pub plays: i32,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiRankedNameResult {
    pub name: String,
    pub sub: Option<String>,
    pub art: Option<String>,
    pub id: Option<String>,
    pub ms: i64,
    pub plays: i32,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiReplayAggregate {
    pub total_ms: i64,
    pub total_plays: i32,
    pub songs: Vec<FfiRankedTrackResult>,
    pub artists: Vec<FfiRankedNameResult>,
    pub albums: Vec<FfiRankedNameResult>,
    pub hour_of_day: Vec<i64>,
    pub busiest_day: Option<String>,
    pub busiest_day_ms: i64,
    pub earliest: Option<String>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiReplayMonthTop {
    pub month: String,
    pub song: FfiRankedTrackResult,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiReplayYearAggregate {
    pub summary: FfiReplayAggregate,
    pub day_ms: HashMap<String, i64>,
    pub month_tops: Vec<FfiReplayMonthTop>,
    pub busiest_day_song_id: Option<String>,
}

#[derive(Debug, Clone, Copy, uniffi::Enum)]
pub enum FfiTrackSortOrder {
    TitleAsc,
    TitleDesc,
    ArtistAsc,
    AlbumAsc,
    DateAddedDesc,
    DateModifiedDesc,
    DurationDesc,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiFastTags {
    pub title: Option<String>,
    pub artist: Option<String>,
    pub album: Option<String>,
    pub album_artist: Option<String>,
    pub title_sort: Option<String>,
    pub artist_sort: Option<String>,
    pub album_sort: Option<String>,
    pub album_artist_sort: Option<String>,
    pub duration_ms: Option<i64>,
    pub track_number: Option<i32>,
    pub disc_number: Option<i32>,
    pub sample_rate_hz: Option<i32>,
    pub bits_per_sample: Option<i32>,
    pub channels: Option<i32>,
    pub genre: Option<String>,
    pub year: Option<i32>,
    pub release_date: Option<String>,
    pub replay_gain_track_db: Option<f32>,
    pub replay_gain_album_db: Option<f32>,
    pub replay_gain_track_peak: Option<f32>,
    pub replay_gain_album_peak: Option<f32>,
    pub has_metadata_block: bool,
    pub codec: Option<String>,
    pub is_lossless: Option<bool>,
    pub has_video_track: Option<bool>,
    pub is_mqa: bool,
    pub mqa_original_sample_rate_hz: Option<i32>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiEditableTags {
    pub title: String,
    pub artist: String,
    pub album: String,
    pub album_artist: String,
    pub track_number: Option<i32>,
    pub disc_number: Option<i32>,
    pub genre: String,
    pub year: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiCoverArtSpec {
    pub bytes: Vec<u8>,
    pub mime_type: String,
    pub is_png: bool,
    pub width: i32,
    pub height: i32,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiExtraTagPayload {
    pub plain_lyrics: Option<String>,
    pub word_lyrics: Option<String>,
    pub cover_art: Option<FfiCoverArtSpec>,
    pub replace_cover: bool,
    pub ensure_sidx: bool,
    pub preserve_blank_tags: bool,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiMqaInfo {
    pub is_mqa: bool,
    pub original_sample_rate_hz: Option<i32>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiRva2Result {
    pub ident: String,
    pub gain_db: f32,
    pub peak: Option<f32>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiPlaylistEntry {
    pub location: String,
    pub title: Option<String>,
    pub artist: Option<String>,
    pub track_number: Option<i32>,
    pub clip_start_ms: Option<i64>,
    pub clip_end_ms: Option<i64>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiParsedPlaylist {
    pub title: Option<String>,
    pub entries: Vec<FfiPlaylistEntry>,
    pub album_artist: Option<String>,
    pub year: Option<i32>,
    pub release_date: Option<String>,
    pub genre: Option<String>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiDuplicateCandidate {
    pub stable_key: String,
    pub video_id: String,
    pub title: String,
    pub artist: String,
    pub album: Option<String>,
    pub local_path: Option<String>,
    pub local_uri: Option<String>,
    pub local_format: Option<String>,
    pub duration_sec: Option<i32>,
    pub size_bytes: Option<i64>,
    pub sample_rate_hz: Option<i32>,
    pub bits_per_sample: Option<i32>,
    pub date_added_sec: Option<i64>,
    pub is_cue_clip: bool,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiDuplicateGroup {
    pub signature: String,
    pub title: String,
    pub artist: String,
    pub recommended_keep_key: String,
    pub duplicate_keys: Vec<String>,
    pub reclaimable_bytes: i64,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiFileRevision {
    pub path: String,
    pub modified_ms: i64,
    pub size_bytes: i64,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiScannedAudioFile {
    pub path: String,
    pub file_name: String,
    pub extension: String,
    pub modified_ms: i64,
    pub size_bytes: i64,
    pub tags: Option<FfiFastTags>,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiDirectoryScanResult {
    pub scanned: Vec<FfiScannedAudioFile>,
    pub unchanged_paths: Vec<String>,
    pub total_discovered: u32,
}

impl From<FastTags> for FfiFastTags {
    fn from(t: FastTags) -> Self {
        Self {
            title: t.title,
            artist: t.artist,
            album: t.album,
            album_artist: t.album_artist,
            title_sort: t.title_sort,
            artist_sort: t.artist_sort,
            album_sort: t.album_sort,
            album_artist_sort: t.album_artist_sort,
            duration_ms: t.duration_ms,
            track_number: t.track_number,
            disc_number: t.disc_number,
            sample_rate_hz: t.sample_rate_hz,
            bits_per_sample: t.bits_per_sample,
            channels: t.channels,
            genre: t.genre,
            year: t.year,
            release_date: t.release_date,
            replay_gain_track_db: t.replay_gain_track_db,
            replay_gain_album_db: t.replay_gain_album_db,
            replay_gain_track_peak: t.replay_gain_track_peak,
            replay_gain_album_peak: t.replay_gain_album_peak,
            has_metadata_block: t.has_metadata_block,
            codec: t.codec,
            is_lossless: t.is_lossless,
            has_video_track: t.has_video_track,
            is_mqa: t.is_mqa,
            mqa_original_sample_rate_hz: t.mqa_original_sample_rate_hz,
        }
    }
}

impl From<PlaylistEntry> for FfiPlaylistEntry {
    fn from(e: PlaylistEntry) -> Self {
        Self {
            location: e.location,
            title: e.title,
            artist: e.artist,
            track_number: e.track_number,
            clip_start_ms: e.clip_start_ms,
            clip_end_ms: e.clip_end_ms,
        }
    }
}

impl From<ParsedPlaylist> for FfiParsedPlaylist {
    fn from(p: ParsedPlaylist) -> Self {
        Self {
            title: p.title,
            entries: p.entries.into_iter().map(Into::into).collect(),
            album_artist: p.album_artist,
            year: p.year,
            release_date: p.release_date,
            genre: p.genre,
        }
    }
}

impl From<DuplicateGroupResult> for FfiDuplicateGroup {
    fn from(g: DuplicateGroupResult) -> Self {
        Self {
            signature: g.signature,
            title: g.title,
            artist: g.artist,
            recommended_keep_key: g.recommended_keep_key,
            duplicate_keys: g.duplicate_keys,
            reclaimable_bytes: g.reclaimable_bytes,
        }
    }
}

impl From<ScannedAudioFile> for FfiScannedAudioFile {
    fn from(s: ScannedAudioFile) -> Self {
        Self {
            path: s.path,
            file_name: s.file_name,
            extension: s.extension,
            modified_ms: s.modified_ms,
            size_bytes: s.size_bytes,
            tags: s.tags.map(Into::into),
        }
    }
}

impl From<PlayHistoryEntry> for FfiPlayHistoryEntry {
    fn from(e: PlayHistoryEntry) -> Self {
        Self {
            track_key: e.track_key,
            play_count: e.play_count,
            last_played_ms: e.last_played_ms,
        }
    }
}

impl From<KvBlobEntry> for FfiKvBlobEntry {
    fn from(e: KvBlobEntry) -> Self {
        Self {
            item_key: e.item_key,
            payload_json: e.payload_json,
            updated_at_ms: e.updated_at_ms,
            last_accessed_ms: e.last_accessed_ms,
        }
    }
}

impl From<PeerDeviceRecord> for FfiPeerDeviceRecord {
    fn from(p: PeerDeviceRecord) -> Self {
        Self {
            device_id: p.device_id,
            name: p.name,
            updated_at_ms: p.updated_at_ms,
            months: p
                .months
                .into_iter()
                .map(|(month, md5)| FfiPeerMonthEntry { month, md5 })
                .collect(),
        }
    }
}

impl From<RankedTrackResult> for FfiRankedTrackResult {
    fn from(r: RankedTrackResult) -> Self {
        Self {
            id: r.id,
            title: r.title,
            artist: r.artist,
            album: r.album,
            album_id: r.album_id,
            artist_id: r.artist_id,
            art: r.art,
            ms: r.ms,
            plays: r.plays,
        }
    }
}

impl From<RankedNameResult> for FfiRankedNameResult {
    fn from(r: RankedNameResult) -> Self {
        Self {
            name: r.name,
            sub: r.sub,
            art: r.art,
            id: r.id,
            ms: r.ms,
            plays: r.plays,
        }
    }
}

impl From<ReplayAggregate> for FfiReplayAggregate {
    fn from(a: ReplayAggregate) -> Self {
        Self {
            total_ms: a.total_ms,
            total_plays: a.total_plays,
            songs: a.songs.into_iter().map(Into::into).collect(),
            artists: a.artists.into_iter().map(Into::into).collect(),
            albums: a.albums.into_iter().map(Into::into).collect(),
            hour_of_day: a.hour_of_day,
            busiest_day: a.busiest_day,
            busiest_day_ms: a.busiest_day_ms,
            earliest: a.earliest,
        }
    }
}

impl From<ReplayMonthTopResult> for FfiReplayMonthTop {
    fn from(m: ReplayMonthTopResult) -> Self {
        Self {
            month: m.month,
            song: m.song.into(),
        }
    }
}

impl From<ReplayYearAggregate> for FfiReplayYearAggregate {
    fn from(y: ReplayYearAggregate) -> Self {
        Self {
            summary: y.summary.into(),
            day_ms: y.day_ms,
            month_tops: y.month_tops.into_iter().map(Into::into).collect(),
            busiest_day_song_id: y.busiest_day_song_id,
        }
    }
}

impl From<FfiTrackSortOrder> for TrackSortOrder {
    fn from(o: FfiTrackSortOrder) -> Self {
        match o {
            FfiTrackSortOrder::TitleAsc => Self::TitleAsc,
            FfiTrackSortOrder::TitleDesc => Self::TitleDesc,
            FfiTrackSortOrder::ArtistAsc => Self::ArtistAsc,
            FfiTrackSortOrder::AlbumAsc => Self::AlbumAsc,
            FfiTrackSortOrder::DateAddedDesc => Self::DateAddedDesc,
            FfiTrackSortOrder::DateModifiedDesc => Self::DateModifiedDesc,
            FfiTrackSortOrder::DurationDesc => Self::DurationDesc,
        }
    }
}

#[derive(uniffi::Object)]
pub struct StoreHandle {
    inner: ReChordStore,
}

#[uniffi::export]
impl StoreHandle {
    #[uniffi::constructor]
    pub fn open(db_path: String) -> Result<Arc<Self>, ReChordFfiError> {
        Ok(Arc::new(Self {
            inner: ReChordStore::open(db_path)?,
        }))
    }

    #[uniffi::constructor]
    pub fn open_in_memory() -> Result<Arc<Self>, ReChordFfiError> {
        Ok(Arc::new(Self {
            inner: ReChordStore::open_in_memory()?,
        }))
    }

    pub fn quick_check(&self) -> Result<bool, ReChordFfiError> {
        Ok(self.inner.quick_check()?)
    }

    pub fn trim_memory(&self) -> Result<(), ReChordFfiError> {
        Ok(self.inner.trim_memory()?)
    }

    pub fn checkpoint_durable(&self) -> Result<(), ReChordFfiError> {
        Ok(self.inner.checkpoint_durable()?)
    }

    pub fn migrate_legacy_json(
        &self,
        files_dir: String,
        cache_dir: Option<String>,
    ) -> Result<FfiMigrationReport, ReChordFfiError> {
        let report = rechord_store::migrate::migrate_legacy_json_dir(
            &self.inner,
            Path::new(&files_dir),
            cache_dir.as_deref().map(Path::new),
        )?;
        Ok(FfiMigrationReport {
            migrated_files: report.migrated_files,
            skipped_files: report.skipped_files,
            failed_files: report.failed_files,
            cleaned_backups: report.cleaned_backups,
        })
    }

    pub fn get_kv_blob(
        &self,
        namespace: String,
        item_key: String,
    ) -> Result<Option<String>, ReChordFfiError> {
        Ok(self.inner.get_kv_blob(&namespace, &item_key)?)
    }

    pub fn put_kv_blob(
        &self,
        namespace: String,
        item_key: String,
        schema_version: i32,
        payload_json: String,
    ) -> Result<(), ReChordFfiError> {
        Ok(self
            .inner
            .put_kv_blob(&namespace, &item_key, schema_version, &payload_json)?)
    }

    pub fn delete_kv_blob(
        &self,
        namespace: String,
        item_key: String,
    ) -> Result<(), ReChordFfiError> {
        Ok(self.inner.delete_kv_blob(&namespace, &item_key)?)
    }

    pub fn clear_kv_namespace(&self, namespace: String) -> Result<(), ReChordFfiError> {
        Ok(self.inner.clear_kv_namespace(&namespace)?)
    }

    pub fn prune_kv_namespace_bytes(
        &self,
        namespace: String,
        max_bytes: i64,
    ) -> Result<u32, ReChordFfiError> {
        Ok(self.inner.prune_kv_namespace_bytes(&namespace, max_bytes)?)
    }

    pub fn put_kv_blobs_batch(
        &self,
        namespace: String,
        schema_version: i32,
        ops: Vec<FfiKvWriteOp>,
    ) -> Result<(), ReChordFfiError> {
        let converted: Vec<KvWriteOp> = ops
            .into_iter()
            .map(|o| KvWriteOp {
                item_key: o.item_key,
                payload_json: o.payload_json,
            })
            .collect();
        Ok(self
            .inner
            .put_kv_blobs_batch(&namespace, schema_version, &converted)?)
    }

    pub fn get_kv_namespace(&self, namespace: String) -> Result<Vec<FfiKvBlobEntry>, ReChordFfiError> {
        Ok(self
            .inner
            .get_kv_namespace(&namespace)?
            .into_iter()
            .map(Into::into)
            .collect())
    }

    pub fn list_kv_keys_by_recent(
        &self,
        namespace: String,
        max_age_ms: i64,
        limit: i64,
    ) -> Result<Vec<String>, ReChordFfiError> {
        Ok(self
            .inner
            .list_kv_keys_by_recent(&namespace, max_age_ms, limit)?)
    }

    pub fn list_kv_entries_by_recent(
        &self,
        namespace: String,
        max_age_ms: i64,
        limit: i64,
    ) -> Result<Vec<FfiKvBlobEntry>, ReChordFfiError> {
        Ok(self
            .inner
            .list_kv_entries_by_recent(&namespace, max_age_ms, limit)?
            .into_iter()
            .map(Into::into)
            .collect())
    }

    pub fn prune_kv_namespace_older_than(
        &self,
        namespace: String,
        max_age_ms: i64,
    ) -> Result<u32, ReChordFfiError> {
        Ok(self
            .inner
            .prune_kv_namespace_older_than(&namespace, max_age_ms)?)
    }

    pub fn prune_kv_namespace_max_entries(
        &self,
        namespace: String,
        max_entries: u32,
    ) -> Result<u32, ReChordFfiError> {
        Ok(self
            .inner
            .prune_kv_namespace_max_entries(&namespace, max_entries)?)
    }

    pub fn clear_local_library(&self, source_key: Option<String>) -> Result<(), ReChordFfiError> {
        Ok(self.inner.clear_local_library(source_key.as_deref())?)
    }

    pub fn replace_local_library(
        &self,
        meta: FfiLocalIndexMeta,
        tracks: Vec<FfiLocalTrackRecord>,
        rejected: Vec<FfiLocalRejectedRecord>,
    ) -> Result<(), ReChordFfiError> {
        let meta = LocalIndexMeta {
            source_key: meta.source_key,
            media_store_signature: meta.media_store_signature,
            cue_signature: meta.cue_signature,
            cue_expansion_json: meta.cue_expansion_json,
            updated_at_ms: meta.updated_at_ms,
        };
        let tracks: Vec<LocalTrackRecord> = tracks
            .into_iter()
            .map(|t| LocalTrackRecord {
                stable_key: t.stable_key,
                source_key: t.source_key,
                title: t.title,
                artist: t.artist,
                album: t.album,
                album_artist: t.album_artist,
                genre: t.genre,
                year: t.year,
                release_date_key: t.release_date_key,
                duration_ms: t.duration_ms,
                sample_rate_hz: t.sample_rate_hz,
                bits_per_sample: t.bits_per_sample,
                date_added_sec: t.date_added_sec,
                last_modified_ms: t.last_modified_ms,
                size_bytes: t.size_bytes,
                folder_path: t.folder_path,
                cover_signature: t.cover_signature,
                artwork_revision: t.artwork_revision,
                tag_schema_version: t.tag_schema_version,
                song_json: t.song_json,
            })
            .collect();
        let rejected: Vec<LocalRejectedRecord> = rejected
            .into_iter()
            .map(|r| LocalRejectedRecord {
                file_key: r.file_key,
                modified_ms: r.modified_ms,
                size_bytes: r.size_bytes,
            })
            .collect();
        Ok(self
            .inner
            .replace_local_library(&meta, &tracks, &rejected)?)
    }

    pub fn upsert_local_tracks_batch(
        &self,
        meta: FfiLocalIndexMeta,
        tracks: Vec<FfiLocalTrackRecord>,
        rejected: Vec<FfiLocalRejectedRecord>,
    ) -> Result<(), ReChordFfiError> {
        let meta = LocalIndexMeta {
            source_key: meta.source_key,
            media_store_signature: meta.media_store_signature,
            cue_signature: meta.cue_signature,
            cue_expansion_json: meta.cue_expansion_json,
            updated_at_ms: meta.updated_at_ms,
        };
        let tracks: Vec<LocalTrackRecord> = tracks
            .into_iter()
            .map(|t| LocalTrackRecord {
                stable_key: t.stable_key,
                source_key: t.source_key,
                title: t.title,
                artist: t.artist,
                album: t.album,
                album_artist: t.album_artist,
                genre: t.genre,
                year: t.year,
                release_date_key: t.release_date_key,
                duration_ms: t.duration_ms,
                sample_rate_hz: t.sample_rate_hz,
                bits_per_sample: t.bits_per_sample,
                date_added_sec: t.date_added_sec,
                last_modified_ms: t.last_modified_ms,
                size_bytes: t.size_bytes,
                folder_path: t.folder_path,
                cover_signature: t.cover_signature,
                artwork_revision: t.artwork_revision,
                tag_schema_version: t.tag_schema_version,
                song_json: t.song_json,
            })
            .collect();
        let rejected: Vec<LocalRejectedRecord> = rejected
            .into_iter()
            .map(|r| LocalRejectedRecord {
                file_key: r.file_key,
                modified_ms: r.modified_ms,
                size_bytes: r.size_bytes,
            })
            .collect();
        Ok(self
            .inner
            .upsert_local_tracks_batch(&meta, &tracks, &rejected)?)
    }

    pub fn count_local_tracks(&self, source_key: String) -> Result<i64, ReChordFfiError> {
        Ok(self.inner.count_local_tracks(&source_key)?)
    }

    pub fn count_all_local_tracks(&self) -> Result<i64, ReChordFfiError> {
        Ok(self.inner.count_all_local_tracks()?)
    }

    pub fn load_local_library(&self) -> Result<Option<FfiLocalLibrarySnapshot>, ReChordFfiError> {
        let Some(snap) = self.inner.load_local_library()? else {
            return Ok(None);
        };
        Ok(Some(FfiLocalLibrarySnapshot {
            meta: FfiLocalIndexMeta {
                source_key: snap.meta.source_key,
                media_store_signature: snap.meta.media_store_signature,
                cue_signature: snap.meta.cue_signature,
                cue_expansion_json: snap.meta.cue_expansion_json,
                updated_at_ms: snap.meta.updated_at_ms,
            },
            tracks: snap
                .tracks
                .into_iter()
                .map(|t| FfiLocalTrackRecord {
                    stable_key: t.stable_key,
                    source_key: t.source_key,
                    title: t.title,
                    artist: t.artist,
                    album: t.album,
                    album_artist: t.album_artist,
                    genre: t.genre,
                    year: t.year,
                    release_date_key: t.release_date_key,
                    duration_ms: t.duration_ms,
                    sample_rate_hz: t.sample_rate_hz,
                    bits_per_sample: t.bits_per_sample,
                    date_added_sec: t.date_added_sec,
                    last_modified_ms: t.last_modified_ms,
                    size_bytes: t.size_bytes,
                    folder_path: t.folder_path,
                    cover_signature: t.cover_signature,
                    artwork_revision: t.artwork_revision,
                    tag_schema_version: t.tag_schema_version,
                    song_json: t.song_json,
                })
                .collect(),
            rejected: snap
                .rejected
                .into_iter()
                .map(|r| FfiLocalRejectedRecord {
                    file_key: r.file_key,
                    modified_ms: r.modified_ms,
                    size_bytes: r.size_bytes,
                })
                .collect(),
        }))
    }

    pub fn query_local_tracks_page(
        &self,
        source_key: String,
        order: FfiTrackSortOrder,
        limit: i64,
        offset: i64,
    ) -> Result<Vec<String>, ReChordFfiError> {
        Ok(self
            .inner
            .query_local_tracks_page(&source_key, order.into(), limit, offset)?)
    }

    pub fn search_local_tracks_fts(
        &self,
        source_key: String,
        query: String,
        limit: i64,
    ) -> Result<Vec<String>, ReChordFfiError> {
        Ok(self
            .inner
            .search_local_tracks_fts(&source_key, &query, limit)?)
    }

    pub fn search_local_tracks_fts_keys(
        &self,
        source_key: String,
        query: String,
        limit: i64,
    ) -> Result<Vec<String>, ReChordFfiError> {
        Ok(self
            .inner
            .search_local_tracks_fts_keys(&source_key, &query, limit)?)
    }

    pub fn get_remote_tag(
        &self,
        provider: String,
        entry_key: String,
        size_bytes: i64,
        last_modified_ms: i64,
        schema_version: i32,
        etag: Option<String>,
    ) -> Result<Option<String>, ReChordFfiError> {
        Ok(self.inner.get_remote_tag(
            &provider,
            &entry_key,
            size_bytes,
            last_modified_ms,
            schema_version,
            etag.as_deref(),
        )?)
    }

    #[allow(clippy::too_many_arguments)]
    pub fn put_remote_tag(
        &self,
        provider: String,
        entry_key: String,
        size_bytes: i64,
        last_modified_ms: i64,
        schema_version: i32,
        etag: Option<String>,
        tags_json: String,
    ) -> Result<(), ReChordFfiError> {
        Ok(self.inner.put_remote_tag(
            &provider,
            &entry_key,
            size_bytes,
            last_modified_ms,
            schema_version,
            etag.as_deref(),
            &tags_json,
        )?)
    }

    pub fn record_local_play(
        &self,
        track_key: String,
        played_at_ms: i64,
    ) -> Result<(), ReChordFfiError> {
        Ok(self.inner.record_local_play(&track_key, played_at_ms)?)
    }

    pub fn record_local_play_start(
        &self,
        track_key: String,
        played_at_ms: i64,
    ) -> Result<(), ReChordFfiError> {
        Ok(self
            .inner
            .record_local_play_start(&track_key, played_at_ms)?)
    }

    pub fn record_local_counted_play(&self, track_key: String) -> Result<(), ReChordFfiError> {
        Ok(self.inner.record_local_counted_play(&track_key)?)
    }

    pub fn upsert_local_play_history_batch(
        &self,
        entries: Vec<FfiPlayHistoryEntry>,
    ) -> Result<(), ReChordFfiError> {
        let converted: Vec<PlayHistoryEntry> = entries
            .into_iter()
            .map(|e| PlayHistoryEntry {
                track_key: e.track_key,
                play_count: e.play_count,
                last_played_ms: e.last_played_ms,
            })
            .collect();
        Ok(self.inner.upsert_local_play_history_batch(&converted)?)
    }

    pub fn recent_local_plays(&self, limit: i64) -> Result<Vec<FfiPlayHistoryEntry>, ReChordFfiError> {
        Ok(self
            .inner
            .recent_local_plays(limit)?
            .into_iter()
            .map(Into::into)
            .collect())
    }

    pub fn most_played_local(&self, limit: i64) -> Result<Vec<FfiPlayHistoryEntry>, ReChordFfiError> {
        Ok(self
            .inner
            .most_played_local(limit)?
            .into_iter()
            .map(Into::into)
            .collect())
    }

    pub fn clear_local_play_history(&self) -> Result<(), ReChordFfiError> {
        Ok(self.inner.clear_local_play_history()?)
    }

    pub fn get_listening_bucket(&self, month: String) -> Result<Option<String>, ReChordFfiError> {
        Ok(self.inner.get_listening_bucket(&month)?)
    }

    pub fn put_listening_bucket(
        &self,
        month: String,
        payload_json: String,
        updated_at_ms: i64,
    ) -> Result<(), ReChordFfiError> {
        Ok(self
            .inner
            .put_listening_bucket(&month, &payload_json, updated_at_ms)?)
    }

    pub fn merge_legacy_listening_bucket(
        &self,
        month: String,
        legacy_json: String,
        updated_at_ms: i64,
    ) -> Result<(), ReChordFfiError> {
        Ok(self
            .inner
            .merge_legacy_listening_bucket(&month, &legacy_json, updated_at_ms)?)
    }

    pub fn replace_all_listening_buckets(
        &self,
        buckets: Vec<FfiListeningBucketPair>,
    ) -> Result<(), ReChordFfiError> {
        let converted: Vec<(String, String)> = buckets
            .into_iter()
            .map(|b| (b.month, b.payload_json))
            .collect();
        Ok(self.inner.replace_all_listening_buckets(&converted)?)
    }

    pub fn delete_listening_bucket(&self, month: String) -> Result<(), ReChordFfiError> {
        Ok(self.inner.delete_listening_bucket(&month)?)
    }

    pub fn clear_listening_buckets(&self) -> Result<(), ReChordFfiError> {
        Ok(self.inner.clear_listening_buckets()?)
    }

    pub fn list_listening_months(&self) -> Result<Vec<String>, ReChordFfiError> {
        Ok(self.inner.list_listening_months()?)
    }

    pub fn export_all_listening_buckets(&self) -> Result<Vec<String>, ReChordFfiError> {
        Ok(self.inner.export_all_listening_buckets()?)
    }

    pub fn prune_listening_months(&self, keep_months: i64) -> Result<u32, ReChordFfiError> {
        Ok(self.inner.prune_listening_months(keep_months)?)
    }

    pub fn list_peer_devices(&self) -> Result<Vec<FfiPeerDeviceRecord>, ReChordFfiError> {
        Ok(self
            .inner
            .list_peer_devices()?
            .into_iter()
            .map(Into::into)
            .collect())
    }

    pub fn list_peer_months(&self) -> Result<Vec<String>, ReChordFfiError> {
        Ok(self.inner.list_peer_months()?)
    }

    pub fn get_peer_buckets_for_month(
        &self,
        month: String,
    ) -> Result<Vec<String>, ReChordFfiError> {
        Ok(self.inner.get_peer_buckets_for_month(&month)?)
    }

    pub fn put_peer_month(
        &self,
        device_id: String,
        name: String,
        updated_at_ms: i64,
        month: String,
        payload_json: String,
        md5: String,
    ) -> Result<(), ReChordFfiError> {
        Ok(self.inner.put_peer_month(
            &device_id,
            &name,
            updated_at_ms,
            &month,
            &payload_json,
            &md5,
        )?)
    }

    pub fn put_peer_month_if_absent(
        &self,
        device_id: String,
        name: String,
        updated_at_ms: i64,
        month: String,
        payload_json: String,
        md5: String,
    ) -> Result<(), ReChordFfiError> {
        Ok(self.inner.put_peer_month_if_absent(
            &device_id,
            &name,
            updated_at_ms,
            &month,
            &payload_json,
            &md5,
        )?)
    }

    pub fn touch_peer_device(
        &self,
        device_id: String,
        name: String,
        updated_at_ms: i64,
    ) -> Result<(), ReChordFfiError> {
        Ok(self
            .inner
            .touch_peer_device(&device_id, &name, updated_at_ms)?)
    }

    pub fn touch_peer_device_if_absent(
        &self,
        device_id: String,
        name: String,
        updated_at_ms: i64,
    ) -> Result<(), ReChordFfiError> {
        Ok(self
            .inner
            .touch_peer_device_if_absent(&device_id, &name, updated_at_ms)?)
    }

    pub fn remove_peer_month(
        &self,
        device_id: String,
        month: String,
    ) -> Result<(), ReChordFfiError> {
        Ok(self.inner.remove_peer_month(&device_id, &month)?)
    }

    pub fn remove_peer_device(&self, device_id: String) -> Result<(), ReChordFfiError> {
        Ok(self.inner.remove_peer_device(&device_id)?)
    }

    pub fn clear_peer_listening(&self) -> Result<(), ReChordFfiError> {
        Ok(self.inner.clear_peer_listening()?)
    }

    pub fn compute_replay_summary(
        &self,
        months: Vec<String>,
        range_start: Option<String>,
        range_end: Option<String>,
    ) -> Result<FfiReplayAggregate, ReChordFfiError> {
        Ok(self
            .inner
            .compute_replay_summary(&months, range_start.as_deref(), range_end.as_deref())?
            .into())
    }

    pub fn compute_replay_year(
        &self,
        year: i32,
    ) -> Result<FfiReplayYearAggregate, ReChordFfiError> {
        Ok(self.inner.compute_replay_year(year)?.into())
    }
}

#[uniffi::export]
pub fn replay_primary_artist(credit: String) -> Option<String> {
    rechord_store::stats::primary_artist(&credit)
}

#[uniffi::export]
pub fn core_version() -> String {
    format!(
        "rechord-core/{} (schema=v{}, tags=v{})",
        env!("CARGO_PKG_VERSION"),
        rechord_store::schema::SCHEMA_VERSION,
        rechord_tags::TAG_SCHEMA_VERSION
    )
}

#[uniffi::export]
pub fn read_audio_tags(path: String) -> Result<FfiFastTags, ReChordFfiError> {
    Ok(rechord_tags::read_tags_from_path(path)?.into())
}

#[uniffi::export]
pub fn read_audio_tags_from_bytes(
    bytes: Vec<u8>,
    ext: String,
    file_size: i64,
) -> Option<FfiFastTags> {
    rechord_tags::read_tags_from_bytes(&bytes, &ext, file_size).map(Into::into)
}

#[uniffi::export]
pub fn read_audio_tags_from_fd(fd: i32, ext: String, file_size: i64) -> Option<FfiFastTags> {
    rechord_tags::read_tags_from_fd(fd, &ext, file_size).map(Into::into)
}

#[uniffi::export]
pub fn read_id3v2_tags_from_bytes(bytes: Vec<u8>, max_bytes: i32) -> Option<FfiFastTags> {
    let mut cursor = std::io::Cursor::new(bytes);
    rechord_tags::id3::read_id3v2_stream(&mut cursor, max_bytes.max(0) as usize).map(Into::into)
}

#[uniffi::export]
pub fn read_embedded_picture_from_path(path: String, max_bytes: i32) -> Option<Vec<u8>> {
    rechord_tags::read_embedded_picture_from_path(path, max_bytes.max(0) as usize)
}

#[uniffi::export]
pub fn read_embedded_picture_from_bytes(
    bytes: Vec<u8>,
    ext: String,
    max_bytes: i32,
) -> Option<Vec<u8>> {
    rechord_tags::read_embedded_picture_from_bytes(&bytes, &ext, max_bytes.max(0) as usize)
}

#[uniffi::export]
pub fn supports_tag_write_extension(ext: Option<String>) -> bool {
    rechord_tags::supports_write_extension(ext.as_deref())
}

fn to_editable(t: FfiEditableTags) -> EditableTags {
    EditableTags {
        title: t.title,
        artist: t.artist,
        album: t.album,
        album_artist: t.album_artist,
        track_number: t.track_number,
        disc_number: t.disc_number,
        genre: t.genre,
        year: t.year,
    }
}

fn to_extra_payload(e: FfiExtraTagPayload) -> ExtraTagPayload {
    ExtraTagPayload {
        plain_lyrics: e.plain_lyrics,
        word_lyrics: e.word_lyrics,
        cover_art: e.cover_art.map(|c| CoverArtSpec {
            bytes: c.bytes,
            mime_type: c.mime_type,
            is_png: c.is_png,
            width: c.width,
            height: c.height,
        }),
        replace_cover: e.replace_cover,
        ensure_sidx: e.ensure_sidx,
        preserve_blank_tags: e.preserve_blank_tags,
    }
}

#[uniffi::export]
pub fn rewrite_audio_tags_streaming(
    input_path: String,
    output_path: String,
    ext_hint: Option<String>,
    tags: Option<FfiEditableTags>,
    extras: FfiExtraTagPayload,
) -> bool {
    let editable = tags.map(to_editable);
    let extra = to_extra_payload(extras);
    rechord_tags::rewrite_audio_tags_streaming(
        Path::new(&input_path),
        Path::new(&output_path),
        ext_hint.as_deref(),
        editable.as_ref(),
        &extra,
    )
}

#[uniffi::export]
pub fn rewrite_audio_tags_bytes(
    bytes: Vec<u8>,
    ext_hint: String,
    tags: Option<FfiEditableTags>,
    extras: FfiExtraTagPayload,
) -> Option<Vec<u8>> {
    let editable = tags.map(to_editable);
    let extra = to_extra_payload(extras);
    rechord_tags::rewrite_audio_tags_bytes(&bytes, &ext_hint, editable.as_ref(), &extra)
}

#[uniffi::export]
pub fn ensure_mp4_sidx_bytes(bytes: Vec<u8>) -> Option<Vec<u8>> {
    rechord_tags::mp4::ensure_sidx_bytes(&bytes)
}

#[uniffi::export]
pub fn write_audio_tags(
    path: String,
    tags: FfiEditableTags,
    cover_bytes: Option<Vec<u8>>,
    cover_mime: Option<String>,
    replace_cover: bool,
) -> Result<(), ReChordFfiError> {
    let editable = to_editable(tags);
    rechord_tags::write_tags_to_path(
        path,
        &editable,
        cover_bytes.as_deref(),
        cover_mime.as_deref(),
        replace_cover,
    )?;
    Ok(())
}

#[uniffi::export]
pub fn parse_mqa_tags(comments: HashMap<String, String>) -> FfiMqaInfo {
    let (is_mqa, original_sample_rate_hz) = rechord_tags::util::parse_mqa_info(&comments);
    FfiMqaInfo {
        is_mqa,
        original_sample_rate_hz,
    }
}

#[uniffi::export]
pub fn join_unique_tag_values(existing: Option<String>, addition: String) -> String {
    rechord_tags::util::join_unique_tag_value(existing.as_deref(), &addition)
}

#[uniffi::export]
pub fn parse_vorbis_comment_bytes(data: Vec<u8>) -> HashMap<String, String> {
    rechord_tags::flac::parse_vorbis_comment_map(&data)
}

#[uniffi::export]
pub fn parse_vorbis_year_map(comments: HashMap<String, String>) -> Option<i32> {
    rechord_tags::util::parse_vorbis_year(&comments)
}

#[uniffi::export]
pub fn parse_vorbis_release_date_map(comments: HashMap<String, String>) -> Option<String> {
    rechord_tags::util::parse_vorbis_release_date(&comments)
}

#[uniffi::export]
pub fn resolve_id3_release_date_value(
    year: Option<i32>,
    primary_date: Option<String>,
    fallback_date: Option<String>,
    tdat_raw: Option<String>,
) -> Option<String> {
    rechord_tags::util::resolve_id3_release_date(
        year,
        primary_date.as_deref(),
        fallback_date.as_deref(),
        tdat_raw.as_deref(),
    )
}

#[uniffi::export]
pub fn clean_id3_genre_value(raw: Option<String>, allow_bare_numeric: bool) -> Option<String> {
    rechord_tags::util::clean_id3_genre(raw.as_deref(), allow_bare_numeric)
}

#[uniffi::export]
pub fn id3v1_genre_name_value(index: i32) -> Option<String> {
    rechord_tags::util::id3v1_genre_name(index).map(ToString::to_string)
}

#[uniffi::export]
pub fn parse_replay_gain_db_value(raw: Option<String>) -> Option<f32> {
    rechord_tags::util::parse_replay_gain_db(raw.as_deref())
}

#[uniffi::export]
pub fn parse_replay_gain_peak_value(raw: Option<String>) -> Option<f32> {
    rechord_tags::util::parse_replay_gain_peak(raw.as_deref())
}

#[uniffi::export]
pub fn decode_id3_rva2_bytes(data: Vec<u8>) -> Option<FfiRva2Result> {
    rechord_tags::util::decode_id3_rva2(&data).map(|(ident, gain_db, peak)| FfiRva2Result {
        ident,
        gain_db,
        peak,
    })
}

#[uniffi::export]
pub fn parse_extended80_bytes(data: Vec<u8>) -> f64 {
    rechord_tags::util::parse_extended80(&data)
}

#[uniffi::export]
pub fn parse_tag_number(raw: Option<String>) -> Option<i32> {
    rechord_tags::util::parse_number(raw.as_deref())
}

#[uniffi::export]
pub fn compute_ogg_crc32(data: Vec<u8>) -> i32 {
    rechord_tags::util::ogg_crc32(&data) as i32
}

#[uniffi::export]
pub fn parse_playlist_content(content: String, file_name: Option<String>) -> FfiParsedPlaylist {
    rechord_tags::playlist::parse_playlist(&content, file_name.as_deref()).into()
}

#[uniffi::export]
pub fn repair_swapped_utf16_ascii(text: String) -> String {
    rechord_tags::util::repair_swapped_utf16_ascii(&text)
}

#[uniffi::export]
pub fn is_hi_res_audio(
    ext: Option<String>,
    sample_rate_hz: Option<i32>,
    bits_per_sample: Option<i32>,
    codec: Option<String>,
    is_lossless: Option<bool>,
) -> bool {
    rechord_tags::util::is_hi_res_audio(
        ext.as_deref(),
        sample_rate_hz,
        bits_per_sample,
        codec.as_deref(),
        is_lossless,
    )
}

#[uniffi::export]
pub fn parse_release_date(raw: Option<String>) -> Option<String> {
    rechord_tags::util::parse_release_date(raw.as_deref())
}

#[uniffi::export]
pub fn parse_year(raw: Option<String>) -> Option<i32> {
    rechord_tags::util::parse_year(raw.as_deref())
}

#[uniffi::export]
pub fn split_artists(
    raw: String,
    library_protected: Vec<String>,
    known_solo_artists: Vec<String>,
) -> Vec<String> {
    rechord_library::splitter::split_artists(&raw, &library_protected, &known_solo_artists)
}

#[uniffi::export]
pub fn split_genres(raw: String) -> Vec<String> {
    rechord_library::splitter::split_genres(&raw)
}

fn to_duplicate_input(c: FfiDuplicateCandidate) -> DuplicateCandidateInput {
    DuplicateCandidateInput {
        stable_key: c.stable_key,
        video_id: c.video_id,
        title: c.title,
        artist: c.artist,
        album: c.album,
        local_path: c.local_path,
        local_uri: c.local_uri,
        local_format: c.local_format,
        duration_sec: c.duration_sec,
        size_bytes: c.size_bytes,
        sample_rate_hz: c.sample_rate_hz,
        bits_per_sample: c.bits_per_sample,
        date_added_sec: c.date_added_sec,
        is_cue_clip: c.is_cue_clip,
    }
}

#[uniffi::export]
pub fn find_duplicate_tracks(
    candidates: Vec<FfiDuplicateCandidate>,
    dismissed_signatures: Vec<String>,
) -> Vec<FfiDuplicateGroup> {
    let inputs: Vec<DuplicateCandidateInput> =
        candidates.into_iter().map(to_duplicate_input).collect();
    let dismissed: HashSet<String> = dismissed_signatures.into_iter().collect();
    rechord_library::duplicate::find_duplicates(inputs, &dismissed)
        .into_iter()
        .map(Into::into)
        .collect()
}

#[uniffi::export]
pub fn rank_duplicate_candidates(candidates: Vec<FfiDuplicateCandidate>) -> Vec<String> {
    let inputs: Vec<DuplicateCandidateInput> =
        candidates.into_iter().map(to_duplicate_input).collect();
    rechord_library::duplicate::rank_candidates(inputs)
}

#[uniffi::export]
pub fn format_duplicate_specs_label(candidate: FfiDuplicateCandidate) -> String {
    rechord_library::duplicate::format_specs_label(&to_duplicate_input(candidate))
}

#[uniffi::export]
pub fn scan_directory_audio_files(
    roots: Vec<String>,
    excluded_roots: Vec<String>,
    existing_revisions: Vec<FfiFileRevision>,
) -> FfiDirectoryScanResult {
    let rev_map: HashMap<String, FileRevision> = existing_revisions
        .into_iter()
        .map(|r| {
            (
                r.path,
                FileRevision {
                    modified_ms: r.modified_ms,
                    size_bytes: r.size_bytes,
                },
            )
        })
        .collect();
    let res = rechord_library::scan_directories(&roots, &excluded_roots, &rev_map);
    FfiDirectoryScanResult {
        scanned: res.scanned.into_iter().map(Into::into).collect(),
        unchanged_paths: res.unchanged_paths,
        total_discovered: res.total_discovered,
    }
}

// ── Phase 3A: Ranged Embedded Art & Embedded Lyrics ──────────────────────────

#[uniffi::export(callback_interface)]
pub trait FfiRangeReader: Send + Sync {
    fn size(&self) -> i64;
    fn read_at(&self, offset: i64, length: i32) -> Result<Vec<u8>, ReChordFfiError>;
}

struct CallbackRangeReader {
    inner: Box<dyn FfiRangeReader>,
}

impl RangeReader for CallbackRangeReader {
    fn size(&self) -> u64 {
        self.inner.size().max(0) as u64
    }

    fn read_at(&mut self, offset: u64, length: usize) -> Result<Vec<u8>, TagError> {
        let Ok(off) = i64::try_from(offset) else {
            return Ok(Vec::new());
        };
        let len = i32::try_from(length).unwrap_or(i32::MAX);
        self.inner
            .read_at(off, len)
            .map_err(|e| TagError::Io(std::io::Error::other(e.to_string())))
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiExtractedPicture {
    pub bytes: Vec<u8>,
    pub mime: String,
}

impl From<ExtractedPicture> for FfiExtractedPicture {
    fn from(p: ExtractedPicture) -> Self {
        Self {
            bytes: p.bytes,
            mime: p.mime,
        }
    }
}

#[uniffi::export]
pub fn extract_embedded_art_reader(
    reader: Box<dyn FfiRangeReader>,
) -> Result<Option<FfiExtractedPicture>, ReChordFfiError> {
    let mut adapter = CallbackRangeReader { inner: reader };
    Ok(rechord_tags::art::extract_embedded_art(&mut adapter)?.map(Into::into))
}

#[uniffi::export]
pub fn extract_embedded_art_path(
    path: String,
) -> Result<Option<FfiExtractedPicture>, ReChordFfiError> {
    Ok(rechord_tags::art::extract_embedded_art_from_path(path)?.map(Into::into))
}

#[uniffi::export]
pub fn extract_embedded_art_bytes(bytes: Vec<u8>) -> Option<FfiExtractedPicture> {
    rechord_tags::art::extract_embedded_art_from_bytes(&bytes).map(Into::into)
}

#[uniffi::export]
pub fn extract_embedded_lyrics_reader(
    reader: Box<dyn FfiRangeReader>,
) -> Result<Option<String>, ReChordFfiError> {
    let mut adapter = CallbackRangeReader { inner: reader };
    Ok(rechord_tags::lyrics::extract_embedded_lyrics(&mut adapter)?)
}

#[uniffi::export]
pub fn extract_embedded_lyrics_path(path: String) -> Result<Option<String>, ReChordFfiError> {
    Ok(rechord_tags::lyrics::extract_embedded_lyrics_from_path(path)?)
}

#[uniffi::export]
pub fn extract_embedded_lyrics_bytes(bytes: Vec<u8>) -> Option<String> {
    rechord_tags::lyrics::extract_embedded_lyrics_from_bytes(&bytes)
}

// ── Phase 3A: Download MP4 Boxes, CMAF Muxer, DASH, HLS & Path Templates ─────

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiMp4Box {
    pub offset: i32,
    pub header_len: i32,
    pub size: i32,
    pub btype: String,
}

impl From<Mp4Box> for FfiMp4Box {
    fn from(b: Mp4Box) -> Self {
        Self {
            offset: b.offset as i32,
            header_len: b.header_len as i32,
            size: b.size as i32,
            btype: b.btype,
        }
    }
}

impl FfiMp4Box {
    fn to_core(&self) -> Option<Mp4Box> {
        if self.offset < 0 || self.header_len < 0 || self.size < 0 {
            return None;
        }
        Some(Mp4Box {
            offset: self.offset as usize,
            header_len: self.header_len as usize,
            size: self.size as usize,
            btype: self.btype.clone(),
        })
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiMp4Sample {
    pub offset: i32,
    pub size: i32,
    pub duration: i64,
}

impl From<Mp4Sample> for FfiMp4Sample {
    fn from(s: Mp4Sample) -> Self {
        Self {
            offset: s.offset as i32,
            size: s.size as i32,
            duration: s.duration as i64,
        }
    }
}

#[uniffi::export]
pub fn mp4_boxes_parse(bytes: Vec<u8>, start: i32, end: i32) -> Vec<FfiMp4Box> {
    if start < 0 || end < start {
        return Vec::new();
    }
    rechord_download::mp4_boxes::boxes(&bytes, start as usize, end as usize)
        .into_iter()
        .map(Into::into)
        .collect()
}

#[uniffi::export]
pub fn mp4_boxes_samples(
    bytes: Vec<u8>,
    moof: FfiMp4Box,
    track_id: i64,
    trex_duration: i64,
    trex_size: i64,
) -> Option<Vec<FfiMp4Sample>> {
    let core_moof = moof.to_core()?;
    rechord_download::mp4_boxes::samples(
        &bytes,
        &core_moof,
        track_id.max(0) as u64,
        trex_duration.max(0) as u64,
        trex_size.max(0) as u64,
    )
    .map(|list| list.into_iter().map(Into::into).collect())
}

#[uniffi::export]
pub fn mp4_boxes_fragment_duration(
    bytes: Vec<u8>,
    moof: FfiMp4Box,
    track_id: i64,
    trex_duration: i64,
    trex_size: i64,
) -> Option<i64> {
    let core_moof = moof.to_core()?;
    rechord_download::mp4_boxes::fragment_duration(
        &bytes,
        &core_moof,
        track_id.max(0) as u64,
        trex_duration.max(0) as u64,
        trex_size.max(0) as u64,
    )
    .map(|v| v as i64)
}

#[uniffi::export]
pub fn cmaf_strip_m4a_segment(segment: Vec<u8>) -> Vec<u8> {
    rechord_download::cmaf_mux::strip_m4a_segment(&segment)
}

#[derive(uniffi::Object)]
pub struct CmafFlacSession {
    inner: Mutex<CmafFlacAssembler>,
}

#[uniffi::export]
impl CmafFlacSession {
    #[uniffi::constructor]
    pub fn open(init: Vec<u8>, cache_dir: String) -> Result<Arc<Self>, ReChordFfiError> {
        let asm = CmafFlacAssembler::new(&init, Path::new(&cache_dir))?;
        Ok(Arc::new(Self {
            inner: Mutex::new(asm),
        }))
    }

    pub fn push_segment(&self, segment: Vec<u8>) -> Result<(), ReChordFfiError> {
        let mut guard = self.inner.lock().map_err(|_| ReChordFfiError::Download {
            msg: "CMAF session lock poisoned".into(),
        })?;
        Ok(guard.push_segment(&segment)?)
    }

    pub fn finish_header(&self) -> Result<Vec<u8>, ReChordFfiError> {
        let mut guard = self.inner.lock().map_err(|_| ReChordFfiError::Download {
            msg: "CMAF session lock poisoned".into(),
        })?;
        Ok(guard.finish_header()?)
    }

    pub fn read_frames_chunk(&self, max_bytes: i32) -> Result<Vec<u8>, ReChordFfiError> {
        let mut guard = self.inner.lock().map_err(|_| ReChordFfiError::Download {
            msg: "CMAF session lock poisoned".into(),
        })?;
        Ok(guard.read_frames_chunk(max_bytes.max(1024) as usize)?)
    }

    pub fn release_temp(&self) {
        if let Ok(mut guard) = self.inner.lock() {
            guard.close();
        }
    }
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiDashPlan {
    pub initialization: String,
    pub media: Vec<String>,
    pub seconds: Vec<f64>,
}

impl From<DashPlan> for FfiDashPlan {
    fn from(p: DashPlan) -> Self {
        Self {
            initialization: p.initialization,
            media: p.media,
            seconds: p.seconds,
        }
    }
}

#[uniffi::export]
pub fn parse_dash_manifest(manifest: String) -> Result<FfiDashPlan, ReChordFfiError> {
    Ok(rechord_download::dash::parse_dash_manifest(&manifest)?.into())
}

#[uniffi::export]
pub fn build_dash_hls_playlist(plan: FfiDashPlan) -> String {
    let core = DashPlan {
        initialization: plan.initialization,
        media: plan.media,
        seconds: plan.seconds,
    };
    rechord_download::dash::build_dash_hls_playlist(&core)
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiHlsPlaylist {
    pub init_uri: Option<String>,
    pub media_uris: Vec<String>,
    pub distinct_uris: Vec<String>,
}

#[uniffi::export]
pub fn parse_hls_playlist(
    playlist: String,
    require_init: bool,
) -> Result<FfiHlsPlaylist, ReChordFfiError> {
    let p = rechord_download::hls::parse_hls_playlist(&playlist, require_init)?;
    Ok(FfiHlsPlaylist {
        init_uri: p.init_uri,
        media_uris: p.media_uris,
        distinct_uris: p.distinct_uris,
    })
}

#[uniffi::export]
pub fn rewrite_hls_playlist_local(
    playlist: String,
    local_names: HashMap<String, String>,
) -> String {
    rechord_download::hls::rewrite_hls_playlist_local(&playlist, &local_names)
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiTemplateMetadata {
    pub title: String,
    pub artist: String,
    pub album_artist: Option<String>,
    pub album: Option<String>,
    pub track_number: Option<i32>,
    pub playlist: Option<String>,
    pub id: String,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiRenderedPath {
    pub folders: Vec<String>,
    pub file_name: String,
}

#[derive(Debug, Clone, uniffi::Enum)]
pub enum FfiTemplateValidationError {
    Empty,
    LeadingSlash,
    TrailingSlash,
    EmptySegment,
    ParentTraversal,
    DriveOrSchemePrefix,
    UnclosedBrace,
    StrayClosingBrace,
    NestedBrace,
    EmptyTag,
    UnknownTag {
        found: String,
        suggestion: Option<String>,
    },
    IllegalCharacter {
        ch: String,
    },
    MissingUniqueTag,
}

#[derive(Debug, Clone, Copy, uniffi::Enum)]
pub enum FfiTemplateValidationWarning {
    PlaylistTagInSongTemplate,
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiTemplateValidationResult {
    pub error: Option<FfiTemplateValidationError>,
    pub warning: Option<FfiTemplateValidationWarning>,
}

impl From<TemplateValidationError> for FfiTemplateValidationError {
    fn from(e: TemplateValidationError) -> Self {
        match e {
            TemplateValidationError::Empty => Self::Empty,
            TemplateValidationError::LeadingSlash => Self::LeadingSlash,
            TemplateValidationError::TrailingSlash => Self::TrailingSlash,
            TemplateValidationError::EmptySegment => Self::EmptySegment,
            TemplateValidationError::ParentTraversal => Self::ParentTraversal,
            TemplateValidationError::DriveOrSchemePrefix => Self::DriveOrSchemePrefix,
            TemplateValidationError::UnclosedBrace => Self::UnclosedBrace,
            TemplateValidationError::StrayClosingBrace => Self::StrayClosingBrace,
            TemplateValidationError::NestedBrace => Self::NestedBrace,
            TemplateValidationError::EmptyTag => Self::EmptyTag,
            TemplateValidationError::UnknownTag { found, suggestion } => {
                Self::UnknownTag { found, suggestion }
            }
            TemplateValidationError::IllegalCharacter { ch } => Self::IllegalCharacter { ch },
            TemplateValidationError::MissingUniqueTag => Self::MissingUniqueTag,
        }
    }
}

impl From<TemplateValidationWarning> for FfiTemplateValidationWarning {
    fn from(w: TemplateValidationWarning) -> Self {
        match w {
            TemplateValidationWarning::PlaylistTagInSongTemplate => {
                Self::PlaylistTagInSongTemplate
            }
        }
    }
}

#[uniffi::export]
pub fn validate_download_template(
    raw_template: String,
    is_playlist: bool,
) -> FfiTemplateValidationResult {
    let res = rechord_download::path_template::validate_template(&raw_template, is_playlist);
    FfiTemplateValidationResult {
        error: res.error.map(Into::into),
        warning: res.warning.map(Into::into),
    }
}

#[uniffi::export]
pub fn effective_download_template(raw_template: Option<String>, is_playlist: bool) -> String {
    rechord_download::path_template::effective_template(raw_template.as_deref(), is_playlist)
}

#[uniffi::export]
pub fn render_download_template(
    template: Option<String>,
    meta: FfiTemplateMetadata,
    extension: String,
    is_playlist: bool,
) -> FfiRenderedPath {
    let core = TemplateMetadata {
        title: meta.title,
        artist: meta.artist,
        album_artist: meta.album_artist,
        album: meta.album,
        track_number: meta.track_number,
        playlist: meta.playlist,
        id: meta.id,
    };
    let rendered = rechord_download::path_template::render_template(
        template.as_deref(),
        &core,
        &extension,
        is_playlist,
    );
    FfiRenderedPath {
        folders: rendered.folders,
        file_name: rendered.file_name,
    }
}

#[uniffi::export]
pub fn sanitise_download_segment(raw: String) -> String {
    rechord_download::path_template::sanitise_segment(&raw)
}

#[uniffi::export]
pub fn truncate_utf8_segment(input: String, max_bytes: i32) -> String {
    rechord_download::path_template::truncate_utf8(&input, max_bytes.max(0) as usize)
}

#[uniffi::export]
pub fn format_numbered_download_name(name: String, suffix: i32, max_bytes: i32) -> String {
    rechord_download::path_template::format_numbered_file_name(
        &name,
        suffix.max(1) as u32,
        max_bytes.max(1) as usize,
    )
}

#[uniffi::export]
pub fn extract_album_artist_subtitle(subtitle: Option<String>) -> Option<String> {
    rechord_download::path_template::extract_album_artist_from_subtitle(subtitle.as_deref())
}

#[derive(Debug, Clone, uniffi::Record)]
pub struct FfiBreadcrumb {
    pub path: String,
    pub label: String,
}

#[uniffi::export]
pub fn fold_accents_text(text: String) -> String {
    rechord_library::groups::fold_accents(&text)
}

#[uniffi::export]
pub fn normalize_album_artist_name(raw: Option<String>) -> Option<String> {
    rechord_library::groups::normalize_album_artist(raw.as_deref())
}

#[uniffi::export]
pub fn normalize_album_title_name(raw: Option<String>) -> Option<String> {
    rechord_library::groups::normalize_album_title(raw.as_deref())
}

#[uniffi::export]
pub fn deepest_common_directory(paths: Vec<String>, floor: String) -> String {
    rechord_library::groups::deepest_common_dir(&paths, &floor)
}

#[uniffi::export]
pub fn immediate_child_directories(parent: String, all_dirs: Vec<String>) -> Vec<String> {
    rechord_library::groups::immediate_child_dir_paths(&parent, &all_dirs)
}

#[uniffi::export]
pub fn build_directory_breadcrumbs(
    dir_path: String,
    volume_labels: HashMap<String, String>,
    external_fallback: String,
    internal_label: String,
) -> Vec<FfiBreadcrumb> {
    rechord_library::groups::build_breadcrumbs(
        &dir_path,
        &volume_labels,
        &external_fallback,
        &internal_label,
    )
    .into_iter()
    .map(|(path, label)| FfiBreadcrumb { path, label })
    .collect()
}

#[uniffi::export]
pub fn format_readable_directory_path(
    dir_path: String,
    volume_labels: HashMap<String, String>,
    external_fallback: String,
) -> String {
    rechord_library::groups::readable_path(&dir_path, &volume_labels, &external_fallback)
}

#[uniffi::export]
pub fn resolve_directory_volume_root(
    dir_path: String,
    volume_labels: HashMap<String, String>,
    external_fallback: String,
) -> String {
    rechord_library::groups::resolve_volume_root(&dir_path, &volume_labels, &external_fallback)
}

#[uniffi::export]
pub fn resolve_directory_external_root(
    dir_path: String,
    volume_labels: HashMap<String, String>,
    external_fallback: String,
) -> Option<FfiBreadcrumb> {
    rechord_library::groups::resolve_external_root(&dir_path, &volume_labels, &external_fallback)
        .map(|(path, label)| FfiBreadcrumb { path, label })
}

/// Zero-copy direct `ByteBuffer` JNI smoke bridge validating bounds-checked Float32 in-place
/// processing (foundation for Phase 2 real-time `rechord-dsp`).
///
/// # Safety
/// Called directly by the JVM/ART JNI layer with a valid `java.nio.ByteBuffer` reference.
#[no_mangle]
pub unsafe extern "system" fn Java_com_music_bitchord_rust_ReChordNative_directBufferGainInPlace(
    env: JNIEnv,
    _class: JClass,
    buffer: JByteBuffer,
    sample_count: jint,
    gain: jfloat,
) -> jboolean {
    let result = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
        if sample_count < 0 || !gain.is_finite() {
            return JNI_FALSE;
        }
        if sample_count == 0 {
            return JNI_TRUE;
        }
        let Ok(ptr) = env.get_direct_buffer_address(&buffer) else {
            return JNI_FALSE;
        };
        let Ok(capacity) = env.get_direct_buffer_capacity(&buffer) else {
            return JNI_FALSE;
        };
        let Some(required_bytes) = (sample_count as usize).checked_mul(std::mem::size_of::<f32>())
        else {
            return JNI_FALSE;
        };
        if ptr.is_null() || capacity < required_bytes {
            return JNI_FALSE;
        }
        let byte_slice = std::slice::from_raw_parts_mut(ptr, required_bytes);
        if (ptr as usize).is_multiple_of(std::mem::align_of::<f32>()) {
            let floats = std::slice::from_raw_parts_mut(ptr as *mut f32, sample_count as usize);
            for s in floats.iter_mut() {
                *s *= gain;
            }
        } else {
            for chunk in byte_slice.as_chunks_mut::<4>().0 {
                let val = f32::from_ne_bytes(*chunk) * gain;
                *chunk = val.to_ne_bytes();
            }
        }
        JNI_TRUE
    }));
    result.unwrap_or(JNI_FALSE)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn ffi_core_version_and_store_smoke() {
        assert!(core_version().starts_with("rechord-core/"));
        let store = StoreHandle::open_in_memory().unwrap();
        assert!(store.quick_check().unwrap());
        store
            .put_kv_blob("test".into(), "k".into(), 1, r#"{"ok":true}"#.into())
            .unwrap();
        assert_eq!(
            store.get_kv_blob("test".into(), "k".into()).unwrap().as_deref(),
            Some(r#"{"ok":true}"#)
        );
    }

    #[test]
    fn ffi_range_reader_io_error_propagates_without_panic() {
        struct ThrowingReader;
        impl FfiRangeReader for ThrowingReader {
            fn size(&self) -> i64 {
                1024
            }
            fn read_at(&self, _offset: i64, _length: i32) -> Result<Vec<u8>, ReChordFfiError> {
                Err(ReChordFfiError::Io {
                    msg: "connection reset".into(),
                })
            }
        }
        let err = extract_embedded_art_reader(Box::new(ThrowingReader)).unwrap_err();
        assert!(err.to_string().contains("connection reset"));
        let unexpected: ReChordFfiError =
            uniffi::UnexpectedUniFFICallbackError::new("boom").into();
        assert!(matches!(unexpected, ReChordFfiError::Io { .. }));
    }
}
