pub mod migrate;
pub mod schema;
pub mod stats;

use std::path::Path;
use std::sync::Mutex;
use std::time::{SystemTime, UNIX_EPOCH};

use rusqlite::{params, Connection, OptionalExtension};
use serde::{Deserialize, Serialize};
use thiserror::Error;

pub const MAX_REMOTE_TAG_ENTRIES: i64 = 20_000;

#[derive(Debug, Error)]
pub enum StoreError {
    #[error("sqlite error: {0}")]
    Sqlite(#[from] rusqlite::Error),
    #[error("io error: {0}")]
    Io(#[from] std::io::Error),
    #[error("json error: {0}")]
    Json(#[from] serde_json::Error),
    #[error("store lock poisoned")]
    LockPoisoned,
    #[error("sqlite integrity check failed")]
    IntegrityCheckFailed,
    #[error("sqlite wal checkpoint busy")]
    CheckpointBusy,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct LocalTrackRecord {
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

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct LocalRejectedRecord {
    pub file_key: String,
    pub modified_ms: i64,
    pub size_bytes: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct LocalIndexMeta {
    pub source_key: String,
    pub media_store_signature: Option<String>,
    pub cue_signature: String,
    pub cue_expansion_json: Option<String>,
    pub updated_at_ms: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct LocalLibrarySnapshot {
    pub meta: LocalIndexMeta,
    pub tracks: Vec<LocalTrackRecord>,
    pub rejected: Vec<LocalRejectedRecord>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct RemoteTagRecord {
    pub entry_key: String,
    pub size_bytes: i64,
    pub last_modified_ms: i64,
    pub schema_version: i32,
    pub etag: Option<String>,
    pub tags_json: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct PlayHistoryEntry {
    pub track_key: String,
    pub play_count: i64,
    pub last_played_ms: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct KvBlobEntry {
    pub item_key: String,
    pub payload_json: String,
    pub updated_at_ms: i64,
    pub last_accessed_ms: i64,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct KvWriteOp {
    pub item_key: String,
    pub payload_json: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct PeerDeviceRecord {
    pub device_id: String,
    pub name: String,
    pub updated_at_ms: i64,
    pub months: Vec<(String, String)>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum TrackSortOrder {
    TitleAsc,
    TitleDesc,
    ArtistAsc,
    AlbumAsc,
    DateAddedDesc,
    DateModifiedDesc,
    DurationDesc,
}

pub struct ReChordStore {
    conn: Mutex<Connection>,
}

fn now_ms() -> i64 {
    SystemTime::now()
        .duration_since(UNIX_EPOCH)
        .map(|d| d.as_millis() as i64)
        .unwrap_or(0)
}

/// Deterministic 64-bit FNV-1a hash stable across all Rust compiler versions and targets.
fn fnv1a_64(bytes: &[u8]) -> u64 {
    let mut hash: u64 = 0xcbf29ce484222325;
    for &b in bytes {
        hash ^= b as u64;
        hash = hash.wrapping_mul(0x100000001b3);
    }
    hash
}

impl ReChordStore {
    pub fn open<P: AsRef<Path>>(path: P) -> Result<Self, StoreError> {
        if let Some(parent) = path.as_ref().parent() {
            if !parent.as_os_str().is_empty() {
                std::fs::create_dir_all(parent)?;
            }
        }
        let conn = Connection::open(path)?;
        schema::apply_migrations(&conn)?;
        Ok(Self {
            conn: Mutex::new(conn),
        })
    }

    pub fn open_in_memory() -> Result<Self, StoreError> {
        let conn = Connection::open_in_memory()?;
        schema::apply_migrations(&conn)?;
        Ok(Self {
            conn: Mutex::new(conn),
        })
    }

    pub(crate) fn with_conn<T, F>(&self, f: F) -> Result<T, StoreError>
    where
        F: FnOnce(&mut Connection) -> Result<T, StoreError>,
    {
        let mut guard = self.conn.lock().map_err(|_| StoreError::LockPoisoned)?;
        f(&mut guard)
    }

    pub fn quick_check(&self) -> Result<bool, StoreError> {
        self.with_conn(|conn| {
            let status: String = conn.query_row("PRAGMA quick_check;", [], |r| r.get(0))?;
            Ok(status.eq_ignore_ascii_case("ok"))
        })
    }

    pub fn has_migration(&self, name: &str) -> Result<bool, StoreError> {
        Ok(self.migration_completed_at(name)?.is_some())
    }

    pub fn migration_completed_at(&self, name: &str) -> Result<Option<i64>, StoreError> {
        self.with_conn(|conn| {
            let found: Option<i64> = conn
                .query_row(
                    "SELECT completed_at_ms FROM migrations_log WHERE migration_name = ?1",
                    params![name],
                    |r| r.get(0),
                )
                .optional()?;
            Ok(found)
        })
    }

    /// Shrinks SQLite's in-process page cache and performs a passive WAL checkpoint.
    pub fn trim_memory(&self) -> Result<(), StoreError> {
        self.with_conn(|conn| {
            conn.execute_batch("PRAGMA shrink_memory; PRAGMA wal_checkpoint(PASSIVE);")?;
            Ok(())
        })
    }

    /// Durably checkpoints WAL to the main DB file before destructive filesystem renames.
    /// Fails closed if another reader/writer prevents checkpointing (`busy != 0`).
    pub fn checkpoint_durable(&self) -> Result<(), StoreError> {
        self.with_conn(|conn| {
            let busy: i64 = conn.query_row("PRAGMA wal_checkpoint(TRUNCATE);", [], |r| r.get(0))?;
            if busy != 0 {
                return Err(StoreError::CheckpointBusy);
            }
            Ok(())
        })
    }

    // ---- KV Blobs (snapshots, custom orders, history blobs, AI filter cache) ----

    pub fn get_kv_blob(
        &self,
        namespace: &str,
        item_key: &str,
    ) -> Result<Option<String>, StoreError> {
        self.with_conn(|conn| {
            let payload: Option<String> = conn
                .query_row(
                    "SELECT payload_json FROM kv_blobs WHERE namespace = ?1 AND item_key = ?2",
                    params![namespace, item_key],
                    |r| r.get(0),
                )
                .optional()?;
            if payload.is_some() {
                let _ = conn.execute(
                    "UPDATE kv_blobs SET last_accessed_ms = ?3 WHERE namespace = ?1 AND item_key = ?2",
                    params![namespace, item_key, now_ms()],
                );
            }
            Ok(payload)
        })
    }

    pub fn put_kv_blob(
        &self,
        namespace: &str,
        item_key: &str,
        schema_version: i32,
        payload_json: &str,
    ) -> Result<(), StoreError> {
        if namespace.trim().is_empty() || item_key.trim().is_empty() || payload_json.trim().is_empty()
        {
            return Ok(());
        }
        let ts = now_ms();
        let size_bytes = payload_json.len() as i64;
        self.with_conn(|conn| {
            conn.execute(
                r#"
                INSERT INTO kv_blobs (namespace, item_key, schema_version, payload_json, size_bytes, updated_at_ms, last_accessed_ms)
                VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?6)
                ON CONFLICT(namespace, item_key) DO UPDATE SET
                    schema_version = excluded.schema_version,
                    payload_json = excluded.payload_json,
                    size_bytes = excluded.size_bytes,
                    updated_at_ms = excluded.updated_at_ms,
                    last_accessed_ms = excluded.last_accessed_ms
                "#,
                params![namespace, item_key, schema_version, payload_json, size_bytes, ts],
            )?;
            Ok(())
        })
    }

    pub fn put_kv_blob_if_newer(
        &self,
        namespace: &str,
        item_key: &str,
        schema_version: i32,
        payload_json: &str,
        updated_at_ms: i64,
    ) -> Result<bool, StoreError> {
        if namespace.trim().is_empty() || item_key.trim().is_empty() || payload_json.trim().is_empty()
        {
            return Ok(false);
        }
        let size_bytes = payload_json.len() as i64;
        self.with_conn(|conn| {
            let changed = conn.execute(
                r#"
                INSERT INTO kv_blobs (namespace, item_key, schema_version, payload_json, size_bytes, updated_at_ms, last_accessed_ms)
                VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?6)
                ON CONFLICT(namespace, item_key) DO UPDATE SET
                    schema_version = excluded.schema_version,
                    payload_json = excluded.payload_json,
                    size_bytes = excluded.size_bytes,
                    updated_at_ms = excluded.updated_at_ms,
                    last_accessed_ms = excluded.last_accessed_ms
                WHERE excluded.updated_at_ms > kv_blobs.updated_at_ms
                "#,
                params![namespace, item_key, schema_version, payload_json, size_bytes, updated_at_ms],
            )?;
            Ok(changed > 0)
        })
    }

    pub fn delete_kv_blob(&self, namespace: &str, item_key: &str) -> Result<(), StoreError> {
        self.with_conn(|conn| {
            conn.execute(
                "DELETE FROM kv_blobs WHERE namespace = ?1 AND item_key = ?2",
                params![namespace, item_key],
            )?;
            Ok(())
        })
    }

    pub fn clear_kv_namespace(&self, namespace: &str) -> Result<(), StoreError> {
        self.with_conn(|conn| {
            conn.execute("DELETE FROM kv_blobs WHERE namespace = ?1", params![namespace])?;
            Ok(())
        })
    }

    pub fn put_kv_blobs_batch(
        &self,
        namespace: &str,
        schema_version: i32,
        ops: &[KvWriteOp],
    ) -> Result<(), StoreError> {
        if namespace.trim().is_empty() || ops.is_empty() {
            return Ok(());
        }
        let ts = now_ms();
        self.with_conn(|conn| {
            let tx = conn.transaction()?;
            {
                let mut upsert = tx.prepare(
                    r#"
                    INSERT INTO kv_blobs (namespace, item_key, schema_version, payload_json, size_bytes, updated_at_ms, last_accessed_ms)
                    VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?6)
                    ON CONFLICT(namespace, item_key) DO UPDATE SET
                        schema_version = excluded.schema_version,
                        payload_json = excluded.payload_json,
                        size_bytes = excluded.size_bytes,
                        updated_at_ms = excluded.updated_at_ms,
                        last_accessed_ms = excluded.last_accessed_ms
                    "#,
                )?;
                let mut delete = tx.prepare(
                    "DELETE FROM kv_blobs WHERE namespace = ?1 AND item_key = ?2",
                )?;
                for op in ops {
                    if op.item_key.trim().is_empty() {
                        continue;
                    }
                    match op.payload_json.as_deref() {
                        Some(payload) if !payload.trim().is_empty() => {
                            let size_bytes = payload.len() as i64;
                            upsert.execute(params![
                                namespace,
                                op.item_key,
                                schema_version,
                                payload,
                                size_bytes,
                                ts
                            ])?;
                        }
                        _ => {
                            delete.execute(params![namespace, op.item_key])?;
                        }
                    }
                }
            }
            tx.commit()?;
            Ok(())
        })
    }

    pub fn get_kv_namespace(&self, namespace: &str) -> Result<Vec<KvBlobEntry>, StoreError> {
        self.with_conn(|conn| {
            let mut stmt = conn.prepare(
                r#"
                SELECT item_key, payload_json, updated_at_ms, last_accessed_ms
                FROM kv_blobs
                WHERE namespace = ?1
                ORDER BY item_key ASC
                "#,
            )?;
            let rows = stmt
                .query_map(params![namespace], |r| {
                    Ok(KvBlobEntry {
                        item_key: r.get(0)?,
                        payload_json: r.get(1)?,
                        updated_at_ms: r.get(2)?,
                        last_accessed_ms: r.get(3)?,
                    })
                })?
                .collect::<Result<Vec<_>, _>>()?;
            Ok(rows)
        })
    }

    pub fn list_kv_keys_by_recent(
        &self,
        namespace: &str,
        max_age_ms: i64,
        limit: i64,
    ) -> Result<Vec<String>, StoreError> {
        let clamped_limit = limit.clamp(1, 5000);
        let cutoff = if max_age_ms > 0 {
            now_ms().saturating_sub(max_age_ms)
        } else {
            0
        };
        self.with_conn(|conn| {
            let mut stmt = conn.prepare(
                r#"
                SELECT item_key
                FROM kv_blobs
                WHERE namespace = ?1 AND MAX(updated_at_ms, last_accessed_ms) >= ?2
                ORDER BY MAX(updated_at_ms, last_accessed_ms) DESC, item_key ASC
                LIMIT ?3
                "#,
            )?;
            let rows = stmt
                .query_map(params![namespace, cutoff, clamped_limit], |r| {
                    r.get::<_, String>(0)
                })?
                .collect::<Result<Vec<_>, _>>()?;
            Ok(rows)
        })
    }

    pub fn list_kv_entries_by_recent(
        &self,
        namespace: &str,
        max_age_ms: i64,
        limit: i64,
    ) -> Result<Vec<KvBlobEntry>, StoreError> {
        let clamped_limit = limit.clamp(1, 5000);
        let cutoff = if max_age_ms > 0 {
            now_ms().saturating_sub(max_age_ms)
        } else {
            0
        };
        self.with_conn(|conn| {
            let mut stmt = conn.prepare(
                r#"
                SELECT item_key, payload_json, updated_at_ms, last_accessed_ms
                FROM kv_blobs
                WHERE namespace = ?1 AND MAX(updated_at_ms, last_accessed_ms) >= ?2
                ORDER BY MAX(updated_at_ms, last_accessed_ms) DESC, item_key ASC
                LIMIT ?3
                "#,
            )?;
            let rows = stmt
                .query_map(params![namespace, cutoff, clamped_limit], |r| {
                    Ok(KvBlobEntry {
                        item_key: r.get(0)?,
                        payload_json: r.get(1)?,
                        updated_at_ms: r.get(2)?,
                        last_accessed_ms: r.get(3)?,
                    })
                })?
                .collect::<Result<Vec<_>, _>>()?;
            Ok(rows)
        })
    }

    pub fn prune_kv_namespace_older_than(
        &self,
        namespace: &str,
        max_age_ms: i64,
    ) -> Result<u32, StoreError> {
        if max_age_ms <= 0 {
            return Ok(0);
        }
        let cutoff = now_ms().saturating_sub(max_age_ms);
        self.with_conn(|conn| {
            let deleted = conn.execute(
                "DELETE FROM kv_blobs WHERE namespace = ?1 AND MAX(updated_at_ms, last_accessed_ms) < ?2",
                params![namespace, cutoff],
            )?;
            Ok(deleted as u32)
        })
    }

    pub fn prune_kv_namespace_max_entries(
        &self,
        namespace: &str,
        max_entries: u32,
    ) -> Result<u32, StoreError> {
        self.with_conn(|conn| {
            let deleted = conn.execute(
                "DELETE FROM kv_blobs
                 WHERE namespace = ?1
                   AND item_key NOT IN (
                       SELECT item_key FROM kv_blobs
                       WHERE namespace = ?1
                       ORDER BY last_accessed_ms DESC, updated_at_ms DESC, item_key ASC
                       LIMIT ?2
                   )",
                params![namespace, max_entries as i64],
            )?;
            Ok(deleted as u32)
        })
    }

    pub fn prune_kv_namespace_bytes(
        &self,
        namespace: &str,
        max_bytes: i64,
    ) -> Result<u32, StoreError> {
        if max_bytes <= 0 {
            return Ok(0);
        }
        self.with_conn(|conn| {
            let mut total: i64 = conn.query_row(
                "SELECT COALESCE(SUM(size_bytes), 0) FROM kv_blobs WHERE namespace = ?1",
                params![namespace],
                |r| r.get(0),
            )?;
            if total <= max_bytes {
                return Ok(0);
            }
            let mut stmt = conn.prepare(
                "SELECT item_key, size_bytes FROM kv_blobs WHERE namespace = ?1 ORDER BY last_accessed_ms ASC",
            )?;
            let rows: Vec<(String, i64)> = stmt
                .query_map(params![namespace], |r| Ok((r.get(0)?, r.get(1)?)))?
                .collect::<Result<Vec<_>, _>>()?;
            drop(stmt);

            let tx = conn.transaction()?;
            let mut evicted = 0u32;
            for (key, sz) in rows {
                if total <= max_bytes {
                    break;
                }
                tx.execute(
                    "DELETE FROM kv_blobs WHERE namespace = ?1 AND item_key = ?2",
                    params![namespace, key],
                )?;
                total -= sz;
                evicted += 1;
            }
            tx.commit()?;
            Ok(evicted)
        })
    }

    // ---- Local Library Index & FTS5 Search ----

    pub fn clear_local_library(&self, source_key: Option<&str>) -> Result<(), StoreError> {
        self.with_conn(|conn| {
            let tx = conn.transaction()?;
            if let Some(src) = source_key {
                tx.execute("DELETE FROM local_tracks_fts WHERE source_key = ?1", params![src])?;
                tx.execute("DELETE FROM local_tracks WHERE source_key = ?1", params![src])?;
                tx.execute("DELETE FROM local_rejected_files WHERE source_key = ?1", params![src])?;
                tx.execute("DELETE FROM local_index_meta WHERE source_key = ?1", params![src])?;
            } else {
                tx.execute("DELETE FROM local_tracks_fts", [])?;
                tx.execute("DELETE FROM local_tracks", [])?;
                tx.execute("DELETE FROM local_rejected_files", [])?;
                tx.execute("DELETE FROM local_index_meta", [])?;
            }
            tx.commit()?;
            Ok(())
        })
    }

    pub fn replace_local_library(
        &self,
        meta: &LocalIndexMeta,
        tracks: &[LocalTrackRecord],
        rejected: &[LocalRejectedRecord],
    ) -> Result<(), StoreError> {
        self.with_conn(|conn| {
            let tx = conn.transaction()?;
            tx.execute(
                "DELETE FROM local_tracks_fts WHERE source_key = ?1",
                params![meta.source_key],
            )?;
            tx.execute(
                "DELETE FROM local_tracks WHERE source_key = ?1",
                params![meta.source_key],
            )?;
            tx.execute(
                "DELETE FROM local_rejected_files WHERE source_key = ?1",
                params![meta.source_key],
            )?;

            tx.execute(
                r#"
                INSERT INTO local_index_meta (source_key, media_store_signature, cue_signature, cue_expansion_json, updated_at_ms)
                VALUES (?1, ?2, ?3, ?4, ?5)
                ON CONFLICT(source_key) DO UPDATE SET
                    media_store_signature = excluded.media_store_signature,
                    cue_signature = excluded.cue_signature,
                    cue_expansion_json = excluded.cue_expansion_json,
                    updated_at_ms = excluded.updated_at_ms
                "#,
                params![
                    meta.source_key,
                    meta.media_store_signature,
                    meta.cue_signature,
                    meta.cue_expansion_json,
                    meta.updated_at_ms
                ],
            )?;

            {
                let mut stmt = tx.prepare(
                    r#"
                    INSERT OR REPLACE INTO local_tracks (
                        source_key, stable_key, title, artist, album, album_artist, genre,
                        year, release_date_key, duration_ms, sample_rate_hz, bits_per_sample,
                        date_added_sec, last_modified_ms, size_bytes, folder_path,
                        cover_signature, artwork_revision, tag_schema_version, song_json
                    ) VALUES (
                        ?1, ?2, ?3, ?4, ?5, ?6, ?7,
                        ?8, ?9, ?10, ?11, ?12,
                        ?13, ?14, ?15, ?16,
                        ?17, ?18, ?19, ?20
                    )
                    "#,
                )?;
                let mut fts_stmt = tx.prepare(
                    "INSERT INTO local_tracks_fts (source_key, stable_key, title, artist, album, album_artist, genre, folder_path) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8)",
                )?;
                for t in tracks {
                    stmt.execute(params![
                        meta.source_key,
                        t.stable_key,
                        t.title,
                        t.artist,
                        t.album,
                        t.album_artist,
                        t.genre,
                        t.year,
                        t.release_date_key,
                        t.duration_ms,
                        t.sample_rate_hz,
                        t.bits_per_sample,
                        t.date_added_sec,
                        t.last_modified_ms,
                        t.size_bytes,
                        t.folder_path,
                        t.cover_signature,
                        t.artwork_revision,
                        t.tag_schema_version,
                        t.song_json,
                    ])?;
                    fts_stmt.execute(params![
                        meta.source_key,
                        t.stable_key,
                        t.title,
                        t.artist,
                        t.album,
                        t.album_artist,
                        t.genre,
                        t.folder_path,
                    ])?;
                }
            }

            {
                let mut rej_stmt = tx.prepare(
                    "INSERT OR REPLACE INTO local_rejected_files (source_key, file_key, modified_ms, size_bytes) VALUES (?1, ?2, ?3, ?4)",
                )?;
                for r in rejected {
                    rej_stmt.execute(params![
                        meta.source_key,
                        r.file_key,
                        r.modified_ms,
                        r.size_bytes
                    ])?;
                }
            }

            tx.commit()?;
            Ok(())
        })
    }

    /// Incrementally upserts a delta batch of local tracks and rejected files for
    /// `meta.source_key` inside one atomic SQLite transaction (used by scan checkpoints
    /// to avoid O(N^2) full-table delete + re-insert as a large import progresses).
    pub fn upsert_local_tracks_batch(
        &self,
        meta: &LocalIndexMeta,
        tracks: &[LocalTrackRecord],
        rejected: &[LocalRejectedRecord],
    ) -> Result<(), StoreError> {
        self.with_conn(|conn| {
            let tx = conn.transaction()?;
            tx.execute(
                r#"
                INSERT INTO local_index_meta (source_key, media_store_signature, cue_signature, cue_expansion_json, updated_at_ms)
                VALUES (?1, ?2, ?3, ?4, ?5)
                ON CONFLICT(source_key) DO UPDATE SET
                    media_store_signature = excluded.media_store_signature,
                    cue_signature = excluded.cue_signature,
                    cue_expansion_json = excluded.cue_expansion_json,
                    updated_at_ms = excluded.updated_at_ms
                "#,
                params![
                    meta.source_key,
                    meta.media_store_signature,
                    meta.cue_signature,
                    meta.cue_expansion_json,
                    meta.updated_at_ms
                ],
            )?;

            if !tracks.is_empty() {
                // Batch-delete existing FTS and rejected entries in chunks (single FTS scan
                // per 500 keys instead of N full scans per checkpoint).
                for chunk in tracks.chunks(500) {
                    let placeholders = (0..chunk.len())
                        .map(|i| format!("?{}", i + 2))
                        .collect::<Vec<_>>()
                        .join(",");
                    let del_fts_sql = format!(
                        "DELETE FROM local_tracks_fts WHERE source_key = ?1 AND stable_key IN ({placeholders})"
                    );
                    let mut del_params: Vec<&dyn rusqlite::ToSql> = Vec::with_capacity(chunk.len() + 1);
                    del_params.push(&meta.source_key);
                    for t in chunk {
                        del_params.push(&t.stable_key);
                    }
                    tx.execute(&del_fts_sql, del_params.as_slice())?;

                    let del_rej_sql = format!(
                        "DELETE FROM local_rejected_files WHERE source_key = ?1 AND file_key IN ({placeholders})"
                    );
                    tx.execute(&del_rej_sql, del_params.as_slice())?;
                }

                let mut stmt = tx.prepare(
                    r#"
                    INSERT OR REPLACE INTO local_tracks (
                        source_key, stable_key, title, artist, album, album_artist, genre,
                        year, release_date_key, duration_ms, sample_rate_hz, bits_per_sample,
                        date_added_sec, last_modified_ms, size_bytes, folder_path,
                        cover_signature, artwork_revision, tag_schema_version, song_json
                    ) VALUES (
                        ?1, ?2, ?3, ?4, ?5, ?6, ?7,
                        ?8, ?9, ?10, ?11, ?12,
                        ?13, ?14, ?15, ?16,
                        ?17, ?18, ?19, ?20
                    )
                    "#,
                )?;
                let mut fts_ins_stmt = tx.prepare(
                    "INSERT INTO local_tracks_fts (source_key, stable_key, title, artist, album, album_artist, genre, folder_path) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8)",
                )?;
                for t in tracks {
                    stmt.execute(params![
                        meta.source_key,
                        t.stable_key,
                        t.title,
                        t.artist,
                        t.album,
                        t.album_artist,
                        t.genre,
                        t.year,
                        t.release_date_key,
                        t.duration_ms,
                        t.sample_rate_hz,
                        t.bits_per_sample,
                        t.date_added_sec,
                        t.last_modified_ms,
                        t.size_bytes,
                        t.folder_path,
                        t.cover_signature,
                        t.artwork_revision,
                        t.tag_schema_version,
                        t.song_json,
                    ])?;
                    fts_ins_stmt.execute(params![
                        meta.source_key,
                        t.stable_key,
                        t.title,
                        t.artist,
                        t.album,
                        t.album_artist,
                        t.genre,
                        t.folder_path,
                    ])?;
                }
            }

            if !rejected.is_empty() {
                let mut rej_stmt = tx.prepare(
                    "INSERT OR REPLACE INTO local_rejected_files (source_key, file_key, modified_ms, size_bytes) VALUES (?1, ?2, ?3, ?4)",
                )?;
                for r in rejected {
                    rej_stmt.execute(params![
                        meta.source_key,
                        r.file_key,
                        r.modified_ms,
                        r.size_bytes
                    ])?;
                }
            }

            tx.commit()?;
            Ok(())
        })
    }

    pub fn count_local_tracks(&self, source_key: &str) -> Result<i64, StoreError> {
        self.with_conn(|conn| {
            let c: i64 = conn.query_row(
                "SELECT COUNT(*) FROM local_tracks WHERE source_key = ?1",
                params![source_key],
                |r| r.get(0),
            )?;
            Ok(c)
        })
    }

    pub fn count_all_local_tracks(&self) -> Result<i64, StoreError> {
        self.with_conn(|conn| {
            let c: i64 = conn.query_row("SELECT COUNT(*) FROM local_tracks", [], |r| r.get(0))?;
            Ok(c)
        })
    }

    /// Loads the latest persisted local library index directly from normalized SQLite tables
    /// (avoiding any monolithic JSON blob allocation on large libraries).
    pub fn load_local_library(&self) -> Result<Option<LocalLibrarySnapshot>, StoreError> {
        self.with_conn(|conn| {
            let meta: Option<LocalIndexMeta> = conn
                .query_row(
                    r#"
                    SELECT source_key, media_store_signature, cue_signature, cue_expansion_json, updated_at_ms
                    FROM local_index_meta
                    ORDER BY updated_at_ms DESC
                    LIMIT 1
                    "#,
                    [],
                    |r| {
                        Ok(LocalIndexMeta {
                            source_key: r.get(0)?,
                            media_store_signature: r.get(1)?,
                            cue_signature: r.get(2)?,
                            cue_expansion_json: r.get(3)?,
                            updated_at_ms: r.get(4)?,
                        })
                    },
                )
                .optional()?;
            let Some(meta) = meta else {
                return Ok(None);
            };
            let mut stmt = conn.prepare(
                r#"
                SELECT
                    source_key, stable_key, title, artist, album, album_artist, genre,
                    year, release_date_key, duration_ms, sample_rate_hz, bits_per_sample,
                    date_added_sec, last_modified_ms, size_bytes, folder_path,
                    cover_signature, artwork_revision, tag_schema_version, song_json
                FROM local_tracks
                WHERE source_key = ?1
                ORDER BY rowid ASC
                "#,
            )?;
            let tracks = stmt
                .query_map(params![meta.source_key], |r| {
                    Ok(LocalTrackRecord {
                        source_key: r.get(0)?,
                        stable_key: r.get(1)?,
                        title: r.get(2)?,
                        artist: r.get(3)?,
                        album: r.get(4)?,
                        album_artist: r.get(5)?,
                        genre: r.get(6)?,
                        year: r.get(7)?,
                        release_date_key: r.get(8)?,
                        duration_ms: r.get(9)?,
                        sample_rate_hz: r.get(10)?,
                        bits_per_sample: r.get(11)?,
                        date_added_sec: r.get(12)?,
                        last_modified_ms: r.get(13)?,
                        size_bytes: r.get(14)?,
                        folder_path: r.get(15)?,
                        cover_signature: r.get(16)?,
                        artwork_revision: r.get(17)?,
                        tag_schema_version: r.get(18)?,
                        song_json: r.get(19)?,
                    })
                })?
                .collect::<Result<Vec<_>, _>>()?;
            let mut rej_stmt = conn.prepare(
                "SELECT file_key, modified_ms, size_bytes FROM local_rejected_files WHERE source_key = ?1",
            )?;
            let rejected = rej_stmt
                .query_map(params![meta.source_key], |r| {
                    Ok(LocalRejectedRecord {
                        file_key: r.get(0)?,
                        modified_ms: r.get(1)?,
                        size_bytes: r.get(2)?,
                    })
                })?
                .collect::<Result<Vec<_>, _>>()?;
            Ok(Some(LocalLibrarySnapshot {
                meta,
                tracks,
                rejected,
            }))
        })
    }

    pub fn query_local_tracks_page(
        &self,
        source_key: &str,
        order: TrackSortOrder,
        limit: i64,
        offset: i64,
    ) -> Result<Vec<String>, StoreError> {
        let order_clause = match order {
            TrackSortOrder::TitleAsc => "title COLLATE NOCASE ASC, stable_key ASC",
            TrackSortOrder::TitleDesc => "title COLLATE NOCASE DESC, stable_key DESC",
            TrackSortOrder::ArtistAsc => {
                "artist COLLATE NOCASE ASC, album COLLATE NOCASE ASC, title COLLATE NOCASE ASC, stable_key ASC"
            }
            TrackSortOrder::AlbumAsc => {
                "album COLLATE NOCASE ASC, title COLLATE NOCASE ASC, stable_key ASC"
            }
            TrackSortOrder::DateAddedDesc => {
                "COALESCE(date_added_sec, 0) DESC, title COLLATE NOCASE ASC, stable_key ASC"
            }
            TrackSortOrder::DateModifiedDesc => {
                "last_modified_ms DESC, title COLLATE NOCASE ASC, stable_key ASC"
            }
            TrackSortOrder::DurationDesc => {
                "duration_ms DESC, title COLLATE NOCASE ASC, stable_key ASC"
            }
        };
        let sql = format!(
            "SELECT song_json FROM local_tracks WHERE source_key = ?1 ORDER BY {order_clause} LIMIT ?2 OFFSET ?3"
        );
        self.with_conn(|conn| {
            let mut stmt = conn.prepare(&sql)?;
            let rows = stmt
                .query_map(params![source_key, limit.max(0), offset.max(0)], |r| {
                    r.get::<_, String>(0)
                })?
                .collect::<Result<Vec<_>, _>>()?;
            Ok(rows)
        })
    }

    pub fn search_local_tracks_fts(
        &self,
        source_key: &str,
        raw_query: &str,
        limit: i64,
    ) -> Result<Vec<String>, StoreError> {
        self.search_local_tracks_column(source_key, raw_query, limit, false)
    }

    /// Returns only matching `stable_key` values (avoiding `song_json` deserialization when
    /// callers already hold live in-memory `Song` instances with overrides/CUE clips).
    pub fn search_local_tracks_fts_keys(
        &self,
        source_key: &str,
        raw_query: &str,
        limit: i64,
    ) -> Result<Vec<String>, StoreError> {
        self.search_local_tracks_column(source_key, raw_query, limit, true)
    }

    fn search_local_tracks_column(
        &self,
        source_key: &str,
        raw_query: &str,
        limit: i64,
        keys_only: bool,
    ) -> Result<Vec<String>, StoreError> {
        let trimmed = raw_query.trim();
        if trimmed.is_empty() {
            return Ok(Vec::new());
        }
        let clamped_limit = limit.clamp(1, 500);
        let fts_query = build_fts_prefix_query(trimmed);
        let fts_sql = if keys_only {
            r#"
            SELECT t.stable_key
            FROM local_tracks_fts f
            JOIN local_tracks t
              ON t.source_key = f.source_key AND t.stable_key = f.stable_key
            WHERE f.source_key = ?1 AND local_tracks_fts MATCH ?2
            ORDER BY bm25(local_tracks_fts), t.stable_key ASC
            LIMIT ?3
            "#
        } else {
            r#"
            SELECT t.song_json
            FROM local_tracks_fts f
            JOIN local_tracks t
              ON t.source_key = f.source_key AND t.stable_key = f.stable_key
            WHERE f.source_key = ?1 AND local_tracks_fts MATCH ?2
            ORDER BY bm25(local_tracks_fts), t.stable_key ASC
            LIMIT ?3
            "#
        };
        let like_sql = if keys_only {
            r#"
            SELECT stable_key
            FROM local_tracks
            WHERE source_key = ?1 AND (
                title LIKE ?2 ESCAPE '\' COLLATE NOCASE OR
                artist LIKE ?2 ESCAPE '\' COLLATE NOCASE OR
                album LIKE ?2 ESCAPE '\' COLLATE NOCASE OR
                album_artist LIKE ?2 ESCAPE '\' COLLATE NOCASE OR
                genre LIKE ?2 ESCAPE '\' COLLATE NOCASE OR
                folder_path LIKE ?2 ESCAPE '\' COLLATE NOCASE
            )
            ORDER BY title COLLATE NOCASE ASC, stable_key ASC
            LIMIT ?3
            "#
        } else {
            r#"
            SELECT song_json
            FROM local_tracks
            WHERE source_key = ?1 AND (
                title LIKE ?2 ESCAPE '\' COLLATE NOCASE OR
                artist LIKE ?2 ESCAPE '\' COLLATE NOCASE OR
                album LIKE ?2 ESCAPE '\' COLLATE NOCASE OR
                album_artist LIKE ?2 ESCAPE '\' COLLATE NOCASE OR
                genre LIKE ?2 ESCAPE '\' COLLATE NOCASE OR
                folder_path LIKE ?2 ESCAPE '\' COLLATE NOCASE
            )
            ORDER BY title COLLATE NOCASE ASC, stable_key ASC
            LIMIT ?3
            "#
        };
        self.with_conn(|conn| {
            let mut rows = if !fts_query.is_empty() {
                let mut stmt = conn.prepare(fts_sql)?;
                let res = stmt
                    .query_map(params![source_key, fts_query, clamped_limit], |r| {
                        r.get::<_, String>(0)
                    })?
                    .collect::<Result<Vec<_>, _>>()?;
                res
            } else {
                Vec::new()
            };
            // Substring fallback for mid-word CJK queries (e.g. "駆ける" in "夜に駆ける") where
            // unicode61 indexes contiguous CJK characters as a single token.
            if rows.is_empty() {
                let escaped = trimmed
                    .replace('\\', "\\\\")
                    .replace('%', "\\%")
                    .replace('_', "\\_");
                let pattern = format!("%{escaped}%");
                let mut stmt = conn.prepare(like_sql)?;
                rows = stmt
                    .query_map(params![source_key, pattern, clamped_limit], |r| {
                        r.get::<_, String>(0)
                    })?
                    .collect::<Result<Vec<_>, _>>()?;
            }
            Ok(rows)
        })
    }

    // ---- Remote Tag Cache (SMB / WebDAV bounded 20k LRU) ----

    pub fn get_remote_tag(
        &self,
        provider: &str,
        entry_key: &str,
        size_bytes: i64,
        last_modified_ms: i64,
        schema_version: i32,
        etag: Option<&str>,
    ) -> Result<Option<String>, StoreError> {
        self.with_conn(|conn| {
            let row: Option<(i64, i64, i32, Option<String>, String)> = conn
                .query_row(
                    r#"
                    SELECT size_bytes, last_modified_ms, schema_version, etag, tags_json
                    FROM remote_tag_cache
                    WHERE provider = ?1 AND entry_key = ?2
                    "#,
                    params![provider, entry_key],
                    |r| Ok((r.get(0)?, r.get(1)?, r.get(2)?, r.get(3)?, r.get(4)?)),
                )
                .optional()?;
            let Some((sz, mtime, ver, stored_etag, json)) = row else {
                return Ok(None);
            };
            if sz != size_bytes
                || mtime != last_modified_ms
                || ver != schema_version
                || stored_etag.as_deref() != etag
            {
                return Ok(None);
            }
            let _ = conn.execute(
                "UPDATE remote_tag_cache SET last_accessed_ms = ?3 WHERE provider = ?1 AND entry_key = ?2",
                params![provider, entry_key, now_ms()],
            );
            Ok(Some(json))
        })
    }

    #[allow(clippy::too_many_arguments)]
    pub fn put_remote_tag(
        &self,
        provider: &str,
        entry_key: &str,
        size_bytes: i64,
        last_modified_ms: i64,
        schema_version: i32,
        etag: Option<&str>,
        tags_json: &str,
    ) -> Result<(), StoreError> {
        let ts = now_ms();
        self.with_conn(|conn| {
            conn.execute(
                r#"
                INSERT INTO remote_tag_cache (
                    provider, entry_key, size_bytes, last_modified_ms, schema_version, etag, tags_json, last_accessed_ms
                ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8)
                ON CONFLICT(provider, entry_key) DO UPDATE SET
                    size_bytes = excluded.size_bytes,
                    last_modified_ms = excluded.last_modified_ms,
                    schema_version = excluded.schema_version,
                    etag = excluded.etag,
                    tags_json = excluded.tags_json,
                    last_accessed_ms = excluded.last_accessed_ms
                "#,
                params![
                    provider,
                    entry_key,
                    size_bytes,
                    last_modified_ms,
                    schema_version,
                    etag,
                    tags_json,
                    ts
                ],
            )?;
            let count: i64 = conn.query_row(
                "SELECT COUNT(*) FROM remote_tag_cache WHERE provider = ?1",
                params![provider],
                |r| r.get(0),
            )?;
            if count > MAX_REMOTE_TAG_ENTRIES {
                let excess = count - MAX_REMOTE_TAG_ENTRIES;
                conn.execute(
                    r#"
                    DELETE FROM remote_tag_cache
                    WHERE provider = ?1 AND entry_key IN (
                        SELECT entry_key FROM remote_tag_cache
                        WHERE provider = ?1
                        ORDER BY last_accessed_ms ASC
                        LIMIT ?2
                    )
                    "#,
                    params![provider, excess],
                )?;
            }
            Ok(())
        })
    }

    #[allow(clippy::too_many_arguments)]
    pub fn put_remote_tag_if_absent(
        &self,
        provider: &str,
        entry_key: &str,
        size_bytes: i64,
        last_modified_ms: i64,
        schema_version: i32,
        etag: Option<&str>,
        tags_json: &str,
    ) -> Result<(), StoreError> {
        let ts = now_ms();
        self.with_conn(|conn| {
            conn.execute(
                r#"
                INSERT OR IGNORE INTO remote_tag_cache (
                    provider, entry_key, size_bytes, last_modified_ms, schema_version, etag, tags_json, last_accessed_ms
                ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8)
                "#,
                params![
                    provider,
                    entry_key,
                    size_bytes,
                    last_modified_ms,
                    schema_version,
                    etag,
                    tags_json,
                    ts
                ],
            )?;
            Ok(())
        })
    }

    // ---- Local Play History ----

    pub fn record_local_play(&self, track_key: &str, played_at_ms: i64) -> Result<(), StoreError> {
        if track_key.trim().is_empty() {
            return Ok(());
        }
        self.with_conn(|conn| {
            conn.execute(
                r#"
                INSERT INTO local_play_history (track_key, play_count, last_played_ms)
                VALUES (?1, 1, ?2)
                ON CONFLICT(track_key) DO UPDATE SET
                    play_count = play_count + 1,
                    last_played_ms = MAX(last_played_ms, excluded.last_played_ms)
                "#,
                params![track_key, played_at_ms],
            )?;
            Ok(())
        })
    }

    pub fn record_local_play_start(
        &self,
        track_key: &str,
        played_at_ms: i64,
    ) -> Result<(), StoreError> {
        if track_key.trim().is_empty() {
            return Ok(());
        }
        self.with_conn(|conn| {
            conn.execute(
                r#"
                INSERT INTO local_play_history (track_key, play_count, last_played_ms)
                VALUES (?1, 0, ?2)
                ON CONFLICT(track_key) DO UPDATE SET
                    last_played_ms = MAX(last_played_ms, excluded.last_played_ms)
                "#,
                params![track_key, played_at_ms],
            )?;
            Ok(())
        })
    }

    pub fn record_local_counted_play(&self, track_key: &str) -> Result<(), StoreError> {
        if track_key.trim().is_empty() {
            return Ok(());
        }
        self.with_conn(|conn| {
            conn.execute(
                r#"
                INSERT INTO local_play_history (track_key, play_count, last_played_ms)
                VALUES (?1, 1, 0)
                ON CONFLICT(track_key) DO UPDATE SET
                    play_count = play_count + 1
                "#,
                params![track_key],
            )?;
            Ok(())
        })
    }

    pub fn upsert_local_play_history_batch(
        &self,
        entries: &[PlayHistoryEntry],
    ) -> Result<(), StoreError> {
        if entries.is_empty() {
            return Ok(());
        }
        self.with_conn(|conn| {
            let tx = conn.transaction()?;
            {
                let mut stmt = tx.prepare(
                    r#"
                    INSERT INTO local_play_history (track_key, play_count, last_played_ms)
                    VALUES (?1, ?2, ?3)
                    ON CONFLICT(track_key) DO UPDATE SET
                        play_count = MAX(play_count, excluded.play_count),
                        last_played_ms = MAX(last_played_ms, excluded.last_played_ms)
                    "#,
                )?;
                for e in entries {
                    if e.track_key.trim().is_empty() {
                        continue;
                    }
                    stmt.execute(params![e.track_key, e.play_count.max(0), e.last_played_ms.max(0)])?;
                }
            }
            tx.commit()?;
            Ok(())
        })
    }

    pub fn recent_local_plays(&self, limit: i64) -> Result<Vec<PlayHistoryEntry>, StoreError> {
        self.with_conn(|conn| {
            let mut stmt = conn.prepare(
                "SELECT track_key, play_count, last_played_ms FROM local_play_history WHERE last_played_ms > 0 ORDER BY last_played_ms DESC LIMIT ?1",
            )?;
            let rows = stmt
                .query_map(params![limit.clamp(1, 2000)], |r| {
                    Ok(PlayHistoryEntry {
                        track_key: r.get(0)?,
                        play_count: r.get(1)?,
                        last_played_ms: r.get(2)?,
                    })
                })?
                .collect::<Result<Vec<_>, _>>()?;
            Ok(rows)
        })
    }

    pub fn most_played_local(&self, limit: i64) -> Result<Vec<PlayHistoryEntry>, StoreError> {
        self.with_conn(|conn| {
            let mut stmt = conn.prepare(
                "SELECT track_key, play_count, last_played_ms FROM local_play_history WHERE play_count > 0 ORDER BY play_count DESC, last_played_ms DESC LIMIT ?1",
            )?;
            let rows = stmt
                .query_map(params![limit.clamp(1, 2000)], |r| {
                    Ok(PlayHistoryEntry {
                        track_key: r.get(0)?,
                        play_count: r.get(1)?,
                        last_played_ms: r.get(2)?,
                    })
                })?
                .collect::<Result<Vec<_>, _>>()?;
            Ok(rows)
        })
    }

    pub fn clear_local_play_history(&self) -> Result<(), StoreError> {
        self.with_conn(|conn| {
            conn.execute("DELETE FROM local_play_history", [])?;
            Ok(())
        })
    }

    // ---- Listening Buckets & Peer Listening (Schema v2) ----

    pub fn get_listening_bucket(&self, month: &str) -> Result<Option<String>, StoreError> {
        if !stats::is_valid_month(month) {
            return Ok(None);
        }
        self.with_conn(|conn| {
            let payload: Option<String> = conn
                .query_row(
                    "SELECT payload_json FROM listening_buckets WHERE month = ?1",
                    params![month],
                    |r| r.get(0),
                )
                .optional()?;
            Ok(payload)
        })
    }

    pub fn put_listening_bucket(
        &self,
        month: &str,
        payload_json: &str,
        updated_at_ms: i64,
    ) -> Result<(), StoreError> {
        if !stats::is_valid_month(month) || payload_json.trim().is_empty() {
            return Ok(());
        }
        let ts = if updated_at_ms > 0 {
            updated_at_ms
        } else {
            now_ms()
        };
        self.with_conn(|conn| {
            conn.execute(
                r#"
                INSERT INTO listening_buckets (month, payload_json, updated_at_ms)
                VALUES (?1, ?2, ?3)
                ON CONFLICT(month) DO UPDATE SET
                    payload_json = excluded.payload_json,
                    updated_at_ms = excluded.updated_at_ms
                "#,
                params![month, payload_json, ts],
            )?;
            Ok(())
        })
    }

    pub fn put_listening_bucket_if_newer(
        &self,
        month: &str,
        payload_json: &str,
        updated_at_ms: i64,
    ) -> Result<bool, StoreError> {
        if !stats::is_valid_month(month) || payload_json.trim().is_empty() {
            return Ok(false);
        }
        let ts = updated_at_ms.max(1);
        self.with_conn(|conn| {
            let changed = conn.execute(
                r#"
                INSERT INTO listening_buckets (month, payload_json, updated_at_ms)
                VALUES (?1, ?2, ?3)
                ON CONFLICT(month) DO UPDATE SET
                    payload_json = excluded.payload_json,
                    updated_at_ms = excluded.updated_at_ms
                WHERE excluded.updated_at_ms > listening_buckets.updated_at_ms
                "#,
                params![month, payload_json, ts],
            )?;
            Ok(changed > 0)
        })
    }

    /// Atomically imports a legacy listening bucket for `month`. If the DB already
    /// holds a live row for `month` (e.g., from a cold-start play before migration ran),
    /// merges the legacy history into the live row so zero listening history is lost.
    ///
    /// Idempotent inside its own transaction via a deterministic content-hash marker in
    /// `migrations_log`, so re-running on the same file after a crash or concurrent
    /// migrator never double-counts listening totals.
    pub fn merge_legacy_listening_bucket(
        &self,
        month: &str,
        legacy_json: &str,
        updated_at_ms: i64,
    ) -> Result<(), StoreError> {
        if !stats::is_valid_month(month) || legacy_json.trim().is_empty() {
            return Ok(());
        }
        let ts = updated_at_ms.max(1);
        let marker = format!(
            "listening_import:{month}:{:016x}",
            fnv1a_64(legacy_json.as_bytes())
        );
        self.with_conn(|conn| {
            let tx = conn.transaction()?;
            let already_imported: Option<i64> = tx
                .query_row(
                    "SELECT completed_at_ms FROM migrations_log WHERE migration_name = ?1",
                    params![marker],
                    |r| r.get(0),
                )
                .optional()?;
            if already_imported.is_some() {
                return Ok(());
            }
            let existing: Option<(String, i64)> = tx
                .query_row(
                    "SELECT payload_json, updated_at_ms FROM listening_buckets WHERE month = ?1",
                    params![month],
                    |r| Ok((r.get(0)?, r.get(1)?)),
                )
                .optional()?;
            match existing {
                None => {
                    tx.execute(
                        "INSERT INTO listening_buckets (month, payload_json, updated_at_ms) VALUES (?1, ?2, ?3)",
                        params![month, legacy_json, ts],
                    )?;
                }
                Some((existing_json, existing_ts)) => {
                    let merged = stats::merge_stored_bucket_json(&existing_json, legacy_json)?;
                    tx.execute(
                        "UPDATE listening_buckets SET payload_json = ?2, updated_at_ms = ?3 WHERE month = ?1",
                        params![month, merged, existing_ts.max(ts)],
                    )?;
                }
            }
            tx.execute(
                "INSERT INTO migrations_log (migration_name, completed_at_ms) VALUES (?1, ?2)",
                params![marker, now_ms()],
            )?;
            tx.commit()?;
            Ok(())
        })
    }

    pub fn replace_all_listening_buckets(
        &self,
        buckets: &[(String, String)],
    ) -> Result<(), StoreError> {
        let ts = now_ms();
        self.with_conn(|conn| {
            let tx = conn.transaction()?;
            tx.execute("DELETE FROM listening_buckets", [])?;
            {
                let mut stmt = tx.prepare(
                    "INSERT OR REPLACE INTO listening_buckets (month, payload_json, updated_at_ms) VALUES (?1, ?2, ?3)",
                )?;
                for (month, payload) in buckets {
                    if !stats::is_valid_month(month) || payload.trim().is_empty() {
                        continue;
                    }
                    stmt.execute(params![month, payload, ts])?;
                }
            }
            tx.commit()?;
            Ok(())
        })
    }

    pub fn delete_listening_bucket(&self, month: &str) -> Result<(), StoreError> {
        self.with_conn(|conn| {
            conn.execute(
                "DELETE FROM listening_buckets WHERE month = ?1",
                params![month],
            )?;
            Ok(())
        })
    }

    pub fn clear_listening_buckets(&self) -> Result<(), StoreError> {
        self.with_conn(|conn| {
            conn.execute("DELETE FROM listening_buckets", [])?;
            Ok(())
        })
    }

    pub fn list_listening_months(&self) -> Result<Vec<String>, StoreError> {
        self.with_conn(|conn| {
            let mut stmt =
                conn.prepare("SELECT month FROM listening_buckets ORDER BY month ASC")?;
            let rows = stmt
                .query_map([], |r| r.get::<_, String>(0))?
                .collect::<Result<Vec<_>, _>>()?;
            Ok(rows)
        })
    }

    pub fn export_all_listening_buckets(&self) -> Result<Vec<String>, StoreError> {
        self.with_conn(|conn| {
            let mut stmt =
                conn.prepare("SELECT payload_json FROM listening_buckets ORDER BY month ASC")?;
            let rows = stmt
                .query_map([], |r| r.get::<_, String>(0))?
                .collect::<Result<Vec<_>, _>>()?;
            Ok(rows)
        })
    }

    pub fn prune_listening_months(&self, keep_months: i64) -> Result<u32, StoreError> {
        if keep_months <= 0 {
            return Ok(0);
        }
        self.with_conn(|conn| {
            let total: i64 =
                conn.query_row("SELECT COUNT(*) FROM listening_buckets", [], |r| r.get(0))?;
            if total <= keep_months {
                return Ok(0);
            }
            let excess = total - keep_months;
            let deleted = conn.execute(
                r#"
                DELETE FROM listening_buckets
                WHERE month IN (
                    SELECT month FROM listening_buckets ORDER BY month ASC LIMIT ?1
                )
                "#,
                params![excess],
            )?;
            Ok(deleted as u32)
        })
    }

    pub fn list_peer_devices(&self) -> Result<Vec<PeerDeviceRecord>, StoreError> {
        self.with_conn(|conn| {
            let mut dev_stmt = conn.prepare(
                "SELECT device_id, name, updated_at_ms FROM peer_devices ORDER BY device_id ASC",
            )?;
            let mut devices: Vec<PeerDeviceRecord> = dev_stmt
                .query_map([], |r| {
                    Ok(PeerDeviceRecord {
                        device_id: r.get(0)?,
                        name: r.get(1)?,
                        updated_at_ms: r.get(2)?,
                        months: Vec::new(),
                    })
                })?
                .collect::<Result<Vec<_>, _>>()?;

            let mut month_stmt = conn.prepare(
                "SELECT device_id, month, COALESCE(md5, '') FROM peer_listening_buckets ORDER BY device_id ASC, month ASC",
            )?;
            let month_rows: Vec<(String, String, String)> = month_stmt
                .query_map([], |r| Ok((r.get(0)?, r.get(1)?, r.get(2)?)))?
                .collect::<Result<Vec<_>, _>>()?;

            for (dev_id, month, md5) in month_rows {
                if let Some(dev) = devices.iter_mut().find(|d| d.device_id == dev_id) {
                    dev.months.push((month, md5));
                }
            }
            Ok(devices)
        })
    }

    pub fn list_peer_months(&self) -> Result<Vec<String>, StoreError> {
        self.with_conn(|conn| {
            let mut stmt = conn.prepare(
                "SELECT DISTINCT month FROM peer_listening_buckets ORDER BY month ASC",
            )?;
            let rows = stmt
                .query_map([], |r| r.get::<_, String>(0))?
                .collect::<Result<Vec<_>, _>>()?;
            Ok(rows)
        })
    }

    pub fn get_peer_buckets_for_month(&self, month: &str) -> Result<Vec<String>, StoreError> {
        if !stats::is_valid_month(month) {
            return Ok(Vec::new());
        }
        self.with_conn(|conn| {
            let mut stmt = conn.prepare(
                r#"
                SELECT payload_json
                FROM peer_listening_buckets
                WHERE month = ?1
                ORDER BY device_id ASC
                "#,
            )?;
            let rows = stmt
                .query_map(params![month], |r| r.get::<_, String>(0))?
                .collect::<Result<Vec<_>, _>>()?;
            Ok(rows)
        })
    }

    pub fn put_peer_month(
        &self,
        device_id: &str,
        name: &str,
        updated_at_ms: i64,
        month: &str,
        payload_json: &str,
        md5: &str,
    ) -> Result<(), StoreError> {
        if !stats::is_valid_device_id(device_id)
            || !stats::is_valid_month(month)
            || payload_json.trim().is_empty()
        {
            return Ok(());
        }
        self.with_conn(|conn| {
            let tx = conn.transaction()?;
            tx.execute(
                r#"
                INSERT INTO peer_devices (device_id, name, updated_at_ms)
                VALUES (?1, ?2, ?3)
                ON CONFLICT(device_id) DO UPDATE SET
                    name = excluded.name,
                    updated_at_ms = excluded.updated_at_ms
                "#,
                params![device_id, name, updated_at_ms],
            )?;
            tx.execute(
                r#"
                INSERT INTO peer_listening_buckets (device_id, month, payload_json, md5, updated_at_ms)
                VALUES (?1, ?2, ?3, ?4, ?5)
                ON CONFLICT(device_id, month) DO UPDATE SET
                    payload_json = excluded.payload_json,
                    md5 = excluded.md5,
                    updated_at_ms = excluded.updated_at_ms
                "#,
                params![device_id, month, payload_json, md5, updated_at_ms],
            )?;
            tx.commit()?;
            Ok(())
        })
    }

    pub fn put_peer_month_if_absent(
        &self,
        device_id: &str,
        name: &str,
        updated_at_ms: i64,
        month: &str,
        payload_json: &str,
        md5: &str,
    ) -> Result<(), StoreError> {
        if !stats::is_valid_device_id(device_id)
            || !stats::is_valid_month(month)
            || payload_json.trim().is_empty()
        {
            return Ok(());
        }
        self.with_conn(|conn| {
            let tx = conn.transaction()?;
            tx.execute(
                r#"
                INSERT OR IGNORE INTO peer_devices (device_id, name, updated_at_ms)
                VALUES (?1, ?2, ?3)
                "#,
                params![device_id, name, updated_at_ms],
            )?;
            tx.execute(
                r#"
                INSERT OR IGNORE INTO peer_listening_buckets (device_id, month, payload_json, md5, updated_at_ms)
                VALUES (?1, ?2, ?3, ?4, ?5)
                "#,
                params![device_id, month, payload_json, md5, updated_at_ms],
            )?;
            tx.commit()?;
            Ok(())
        })
    }

    pub fn touch_peer_device(
        &self,
        device_id: &str,
        name: &str,
        updated_at_ms: i64,
    ) -> Result<(), StoreError> {
        if !stats::is_valid_device_id(device_id) {
            return Ok(());
        }
        self.with_conn(|conn| {
            conn.execute(
                r#"
                INSERT INTO peer_devices (device_id, name, updated_at_ms)
                VALUES (?1, ?2, ?3)
                ON CONFLICT(device_id) DO UPDATE SET
                    name = excluded.name,
                    updated_at_ms = excluded.updated_at_ms
                "#,
                params![device_id, name, updated_at_ms],
            )?;
            Ok(())
        })
    }

    pub fn touch_peer_device_if_absent(
        &self,
        device_id: &str,
        name: &str,
        updated_at_ms: i64,
    ) -> Result<(), StoreError> {
        if !stats::is_valid_device_id(device_id) {
            return Ok(());
        }
        self.with_conn(|conn| {
            conn.execute(
                r#"
                INSERT OR IGNORE INTO peer_devices (device_id, name, updated_at_ms)
                VALUES (?1, ?2, ?3)
                "#,
                params![device_id, name, updated_at_ms],
            )?;
            Ok(())
        })
    }

    pub fn remove_peer_month(&self, device_id: &str, month: &str) -> Result<(), StoreError> {
        if !stats::is_valid_device_id(device_id) || !stats::is_valid_month(month) {
            return Ok(());
        }
        self.with_conn(|conn| {
            conn.execute(
                "DELETE FROM peer_listening_buckets WHERE device_id = ?1 AND month = ?2",
                params![device_id, month],
            )?;
            Ok(())
        })
    }

    pub fn remove_peer_device(&self, device_id: &str) -> Result<(), StoreError> {
        if !stats::is_valid_device_id(device_id) {
            return Ok(());
        }
        self.with_conn(|conn| {
            conn.execute(
                "DELETE FROM peer_devices WHERE device_id = ?1",
                params![device_id],
            )?;
            Ok(())
        })
    }

    pub fn clear_peer_listening(&self) -> Result<(), StoreError> {
        self.with_conn(|conn| {
            let tx = conn.transaction()?;
            tx.execute("DELETE FROM peer_listening_buckets", [])?;
            tx.execute("DELETE FROM peer_devices", [])?;
            tx.commit()?;
            Ok(())
        })
    }
}

/// Sanitizes arbitrary user search input into safe FTS5 prefix tokens (`"tok"*`),
/// splitting on punctuation (e.g. `AC/DC` -> `"AC"* "DC"*`, `Don't` -> `"Don"* "t"*`)
/// to match SQLite's `unicode61` tokenizer boundaries.
pub fn build_fts_prefix_query(raw: &str) -> String {
    let mut parts = Vec::new();
    let mut current = String::new();
    for ch in raw.chars() {
        if ch.is_alphanumeric() {
            current.push(ch);
        } else if !current.is_empty() {
            parts.push(format!("\"{current}\"*"));
            current.clear();
        }
    }
    if !current.is_empty() {
        parts.push(format!("\"{current}\"*"));
    }
    parts.join(" ")
}

#[cfg(test)]
mod tests {
    use super::*;
    use tempfile::tempdir;

    fn sample_track(id: &str, title: &str, artist: &str, album: &str) -> LocalTrackRecord {
        LocalTrackRecord {
            stable_key: id.to_string(),
            source_key: "all".to_string(),
            title: title.to_string(),
            artist: artist.to_string(),
            album: album.to_string(),
            album_artist: artist.to_string(),
            genre: "Electronic".to_string(),
            year: Some(2024),
            release_date_key: Some(20240501),
            duration_ms: 210_000,
            sample_rate_hz: Some(96_000),
            bits_per_sample: Some(24),
            date_added_sec: Some(1_700_000_000),
            last_modified_ms: 1_700_000_000_000,
            size_bytes: 42_000_000,
            folder_path: "/storage/emulated/0/Music/FLAC".to_string(),
            cover_signature: "cov1".to_string(),
            artwork_revision: 1,
            tag_schema_version: 9,
            song_json: format!(r#"{{"videoId":"{id}","title":"{title}"}}"#),
        }
    }

    #[test]
    fn fts_search_and_paged_queries_work() {
        let store = ReChordStore::open_in_memory().unwrap();
        let meta = LocalIndexMeta {
            source_key: "all".to_string(),
            media_store_signature: Some("sig1".to_string()),
            cue_signature: String::new(),
            cue_expansion_json: None,
            updated_at_ms: 1234,
        };
        let tracks = vec![
            sample_track("k1", "Midnight City", "M83", "Hurry Up"),
            sample_track("k2", "夜に駆ける", "YOASOBI", "THE BOOK"),
            sample_track("k3", "Around the World", "Daft Punk", "Homework"),
        ];
        store.replace_local_library(&meta, &tracks, &[]).unwrap();
        assert_eq!(store.count_local_tracks("all").unwrap(), 3);

        let page = store
            .query_local_tracks_page("all", TrackSortOrder::TitleAsc, 2, 0)
            .unwrap();
        assert_eq!(page.len(), 2);
        assert!(page[0].contains("Around the World"));

        let hits = store.search_local_tracks_fts("all", "daft", 10).unwrap();
        assert_eq!(hits.len(), 1);
        assert!(hits[0].contains("k3"));

        let cjk_hits = store.search_local_tracks_fts("all", "YOASOBI", 10).unwrap();
        assert_eq!(cjk_hits.len(), 1);
        assert!(cjk_hits[0].contains("k2"));
    }

    #[test]
    fn kv_blobs_and_lru_pruning_work() {
        let store = ReChordStore::open_in_memory().unwrap();
        store.put_kv_blob("library_snapshot", "u1", 1, r#"{"a":111111}"#).unwrap();
        store.put_kv_blob("library_snapshot", "u2", 1, r#"{"b":222222}"#).unwrap();
        assert_eq!(
            store.get_kv_blob("library_snapshot", "u1").unwrap().as_deref(),
            Some(r#"{"a":111111}"#)
        );
        let evicted = store.prune_kv_namespace_bytes("library_snapshot", 15).unwrap();
        assert_eq!(evicted, 1);
    }

    #[test]
    fn legacy_json_migration_is_idempotent_and_backs_up() {
        let dir = tempdir().unwrap();
        let files_dir = dir.path().join("files");
        let liked_dir = files_dir.join("liked_order");
        std::fs::create_dir_all(&liked_dir).unwrap();
        let legacy_file = liked_dir.join("acct1.json");
        std::fs::write(&legacy_file, r#"{"schema":1,"videoIds":["v1","v2"]}"#).unwrap();

        let store = ReChordStore::open(dir.path().join("rechord.db")).unwrap();
        let r1 = migrate::migrate_legacy_json_dir(&store, &files_dir, None).unwrap();
        assert_eq!(r1.migrated_files, 1);
        assert!(!legacy_file.exists());
        assert!(liked_dir.join("acct1.json.bak").exists());
        assert!(store
            .get_kv_blob("liked_order", "acct1")
            .unwrap()
            .unwrap()
            .contains("v2"));

        // Second run is a no-op
        let r2 = migrate::migrate_legacy_json_dir(&store, &files_dir, None).unwrap();
        assert_eq!(r2.migrated_files, 0);
        store.trim_memory().unwrap();
    }

    #[test]
    fn multi_source_fts_punctuation_and_cjk_substrings_work() {
        let store = ReChordStore::open_in_memory().unwrap();
        let meta_a = LocalIndexMeta {
            source_key: "src_a".to_string(),
            media_store_signature: None,
            cue_signature: String::new(),
            cue_expansion_json: None,
            updated_at_ms: 1,
        };
        let meta_b = LocalIndexMeta {
            source_key: "src_b".to_string(),
            media_store_signature: None,
            cue_signature: String::new(),
            cue_expansion_json: None,
            updated_at_ms: 2,
        };
        let mut t1 = sample_track("shared_id", "Back in Black", "AC/DC", "Back in Black");
        t1.source_key = "src_a".to_string();
        let mut t2 = sample_track("cjk_id", "夜に駆ける", "YOASOBI", "THE BOOK");
        t2.source_key = "src_a".to_string();
        let mut t3 = sample_track("shared_id", "Don't Stop Me Now", "Queen", "Jazz");
        t3.source_key = "src_b".to_string();

        store.replace_local_library(&meta_a, &[t1, t2], &[]).unwrap();
        store.replace_local_library(&meta_b, &[t3], &[]).unwrap();

        // Replacing src_b must NOT wipe src_a's rows or FTS entries.
        assert_eq!(store.count_local_tracks("src_a").unwrap(), 2);
        assert_eq!(store.count_local_tracks("src_b").unwrap(), 1);
        assert_eq!(store.search_local_tracks_fts("src_a", "AC/DC", 10).unwrap().len(), 1);
        assert_eq!(store.search_local_tracks_fts("src_a", "駆ける", 10).unwrap().len(), 1);
        assert_eq!(store.search_local_tracks_fts("src_b", "Don't", 10).unwrap().len(), 1);

        // Newer fallback timestamp replaces stale row, while older timestamp does not clobber live row.
        store.put_kv_blob_if_newer("liked_order", "acct1", 1, r#"{"schema":1,"videoIds":["old"]}"#, 100).unwrap();
        assert!(store.get_kv_blob("liked_order", "acct1").unwrap().unwrap().contains("old"));
        store.put_kv_blob_if_newer("liked_order", "acct1", 1, r#"{"schema":1,"videoIds":["newer_fallback"]}"#, 200).unwrap();
        assert!(store.get_kv_blob("liked_order", "acct1").unwrap().unwrap().contains("newer_fallback"));
        store.put_kv_blob_if_newer("liked_order", "acct1", 1, r#"{"schema":1,"videoIds":["stale_legacy"]}"#, 150).unwrap();
        assert!(store.get_kv_blob("liked_order", "acct1").unwrap().unwrap().contains("newer_fallback"));

        store.clear_local_library(Some("src_a")).unwrap();
        assert_eq!(store.count_local_tracks("src_a").unwrap(), 0);
        assert_eq!(store.search_local_tracks_fts("src_a", "AC/DC", 10).unwrap().len(), 0);
        assert_eq!(store.count_local_tracks("src_b").unwrap(), 1);
    }

    #[test]
    fn play_history_tracks_recents_and_counts() {
        let store = ReChordStore::open_in_memory().unwrap();
        store.record_local_play("t1", 100).unwrap();
        store.record_local_play("t2", 200).unwrap();
        store.record_local_play("t1", 300).unwrap();

        let recent = store.recent_local_plays(10).unwrap();
        assert_eq!(recent[0].track_key, "t1");
        assert_eq!(recent[0].play_count, 2);

        let most = store.most_played_local(10).unwrap();
        assert_eq!(most[0].track_key, "t1");
        assert_eq!(most[1].track_key, "t2");
    }

    #[test]
    fn schema_v1_upgrades_to_v2_and_supports_kv_batch_and_peers() {
        let dir = tempdir().unwrap();
        let db_path = dir.path().join("upgrade.db");
        {
            let conn = Connection::open(&db_path).unwrap();
            conn.execute_batch(schema::INIT_PRAGMAS).unwrap();
            conn.execute_batch(schema::SCHEMA_V1).unwrap();
            conn.pragma_update(None, "user_version", 1i32).unwrap();
        }
        let store = ReChordStore::open(&db_path).unwrap();
        assert!(store.quick_check().unwrap());

        store
            .put_kv_blobs_batch(
                "downloads",
                1,
                &[
                    KvWriteOp {
                        item_key: "saved".into(),
                        payload_json: Some(r#"{"v1":"uri1"}"#.into()),
                    },
                    KvWriteOp {
                        item_key: "pending".into(),
                        payload_json: Some(r#"[]"#.into()),
                    },
                ],
            )
            .unwrap();
        assert_eq!(store.get_kv_namespace("downloads").unwrap().len(), 2);

        store
            .put_kv_blobs_batch(
                "downloads",
                1,
                &[KvWriteOp {
                    item_key: "pending".into(),
                    payload_json: None,
                }],
            )
            .unwrap();
        assert_eq!(store.get_kv_namespace("downloads").unwrap().len(), 1);

        store
            .put_peer_month("dev1", "Pixel", 100, "2026-10", r#"{"month":"2026-10"}"#, "abc")
            .unwrap();
        assert_eq!(store.list_peer_devices().unwrap().len(), 1);
        assert_eq!(store.list_peer_months().unwrap(), vec!["2026-10"]);
        store.remove_peer_device("dev1").unwrap();
        assert!(store.list_peer_devices().unwrap().is_empty());
        assert!(store.list_peer_months().unwrap().is_empty());
    }

    #[test]
    fn legacy_json_v2_migration_imports_all_phase3b_stores_idempotently() {
        let dir = tempdir().unwrap();
        let files_dir = dir.path().join("files");
        std::fs::create_dir_all(files_dir.join("listening")).unwrap();
        std::fs::create_dir_all(files_dir.join("listening-peers/peerA")).unwrap();
        std::fs::create_dir_all(files_dir.join("taste_memory")).unwrap();
        std::fs::create_dir_all(files_dir.join("playlist-snapshots")).unwrap();
        std::fs::create_dir_all(files_dir.join("spotify_snapshots")).unwrap();
        std::fs::create_dir_all(files_dir.join("bounded_context")).unwrap();

        std::fs::write(
            files_dir.join("listening/2026-11.json"),
            r#"{"version":1,"month":"2026-11","tracks":[]}"#,
        )
        .unwrap();
        std::fs::write(
            files_dir.join("listening-peers/peerA/index.json"),
            r#"{"deviceId":"peerA","name":"Tablet","updatedAt":500,"months":{"2026-11":"md5x"}}"#,
        )
        .unwrap();
        std::fs::write(
            files_dir.join("listening-peers/peerA/2026-11.json"),
            r#"{"version":1,"month":"2026-11","tracks":[]}"#,
        )
        .unwrap();
        std::fs::write(
            files_dir.join("artist_facts.json"),
            r#"{"version":2,"artists":[]}"#,
        )
        .unwrap();
        std::fs::write(
            files_dir.join("time_of_day_taste.json"),
            r#"{"schema":1,"buckets":{}}"#,
        )
        .unwrap();
        std::fs::write(
            files_dir.join("taste_memory/abc123.json"),
            r#"{"schema":1,"updatedAtMs":10}"#,
        )
        .unwrap();
        std::fs::write(
            files_dir.join("playlist-snapshots/snap1.json"),
            r#"{"schema":1,"listener":"u","browseId":"VL1","checkedAt":1,"songs":[]}"#,
        )
        .unwrap();
        std::fs::write(
            files_dir.join("spotify_snapshots/menu_acc1.json"),
            r#"{"schema":1,"accountKey":"acc1","checkedAt":1,"playlists":[]}"#,
        )
        .unwrap();
        std::fs::write(
            files_dir.join("spotify_snapshots/pl_xyz.json"),
            r#"{"schema":1,"accountKey":"acc1","playlistId":"p1","checkedAt":1,"entries":[]}"#,
        )
        .unwrap();
        std::fs::write(
            files_dir.join("bounded_context/context.json"),
            r#"{"schemaVersion":1}"#,
        )
        .unwrap();
        std::fs::write(
            files_dir.join("bounded_context/window.json"),
            r#"{"schemaVersion":1}"#,
        )
        .unwrap();

        let store = ReChordStore::open(dir.path().join("rechord.db")).unwrap();
        let r1 = migrate::migrate_legacy_json_dir(&store, &files_dir, None).unwrap();
        assert_eq!(r1.failed_files, 0);
        assert_eq!(r1.migrated_files, 11);

        assert!(store.get_listening_bucket("2026-11").unwrap().is_some());
        assert_eq!(store.list_peer_devices().unwrap()[0].name, "Tablet");
        assert!(store.get_kv_blob("artist_facts", "v2").unwrap().is_some());
        assert!(store.get_kv_blob("time_of_day_taste", "v1").unwrap().is_some());
        assert!(store.get_kv_blob("taste_memory", "abc123").unwrap().is_some());
        assert!(store.get_kv_blob("playlist_snapshot", "snap1").unwrap().is_some());
        assert!(store.get_kv_blob("spotify_snapshot_menu", "menu_acc1").unwrap().is_some());
        assert!(store.get_kv_blob("spotify_snapshot_playlist", "pl_xyz").unwrap().is_some());
        assert!(store.get_kv_blob("bounded_context", "context").unwrap().is_some());
        assert!(store.get_kv_blob("bounded_context", "window").unwrap().is_some());
        assert!(files_dir.join("artist_facts.json.bak").exists());

        // Second run is a clean no-op
        let r2 = migrate::migrate_legacy_json_dir(&store, &files_dir, None).unwrap();
        assert_eq!(r2.migrated_files, 0);
    }

    #[test]
    fn legacy_listening_migration_merges_with_existing_live_row_without_data_loss() {
        let dir = tempdir().unwrap();
        let files_dir = dir.path().join("files");
        std::fs::create_dir_all(files_dir.join("listening")).unwrap();
        std::fs::write(
            files_dir.join("listening/2026-12.json"),
            r#"{"version":1,"month":"2026-12","tracks":[{"id":"old1","title":"Old","artist":"A","ms":60000,"plays":1}],"days":{"1":60000}}"#,
        )
        .unwrap();

        let store = ReChordStore::open(dir.path().join("rechord.db")).unwrap();
        // Simulate a cold-start play landing in SQLite BEFORE legacy migration runs.
        store
            .put_listening_bucket(
                "2026-12",
                r#"{"version":1,"month":"2026-12","tracks":[{"id":"new1","title":"New","artist":"B","ms":30000,"plays":1}],"days":{"2":30000}}"#,
                i64::MAX / 2,
            )
            .unwrap();

        let report = migrate::migrate_legacy_json_dir(&store, &files_dir, None).unwrap();
        assert_eq!(report.failed_files, 0);
        assert!(files_dir.join("listening/2026-12.json.bak").exists());

        let agg = store
            .compute_replay_summary(&["2026-12".to_string()], None, None)
            .unwrap();
        assert_eq!(agg.total_ms, 90_000);
        assert_eq!(agg.songs.len(), 2);
        assert!(agg.songs.iter().any(|s| s.id == "old1" && s.ms == 60_000));
        assert!(agg.songs.iter().any(|s| s.id == "new1" && s.ms == 30_000));

        // Re-invoking merge_legacy_listening_bucket with the exact same JSON must NOT double totals.
        let same_legacy = r#"{"version":1,"month":"2026-12","tracks":[{"id":"old1","title":"Old","artist":"A","ms":60000,"plays":1}],"days":{"1":60000}}"#;
        store
            .merge_legacy_listening_bucket("2026-12", same_legacy, 1234)
            .unwrap();
        let agg2 = store
            .compute_replay_summary(&["2026-12".to_string()], None, None)
            .unwrap();
        assert_eq!(agg2.total_ms, 90_000);
        assert_eq!(agg2.songs.len(), 2);
    }

    #[test]
    fn prune_kv_namespace_max_entries_keeps_most_recently_accessed() {
        let store = ReChordStore::open_in_memory().unwrap();
        store
            .put_kv_blob_if_newer("smart_analysis", "a", 3, r#"{"v":1}"#, 100)
            .unwrap();
        store
            .put_kv_blob_if_newer("smart_analysis", "b", 3, r#"{"v":2}"#, 200)
            .unwrap();
        store
            .put_kv_blob_if_newer("smart_analysis", "c", 3, r#"{"v":3}"#, 300)
            .unwrap();
        store
            .put_kv_blob_if_newer("other_ns", "keep", 1, r#"{"v":9}"#, 10)
            .unwrap();

        let deleted = store.prune_kv_namespace_max_entries("smart_analysis", 2).unwrap();
        assert_eq!(deleted, 1);
        assert!(store.get_kv_blob("smart_analysis", "a").unwrap().is_none());
        assert!(store.get_kv_blob("smart_analysis", "b").unwrap().is_some());
        assert!(store.get_kv_blob("smart_analysis", "c").unwrap().is_some());
        assert!(store.get_kv_blob("other_ns", "keep").unwrap().is_some());
    }

    #[test]
    fn migrate_legacy_json_v3_and_7day_bak_expiry() {
        let dir = tempdir().unwrap();
        let files_dir = dir.path().join("files");
        let cache_dir = dir.path().join("cache");
        std::fs::create_dir_all(files_dir.join("smart_analysis")).unwrap();
        std::fs::create_dir_all(files_dir.join("liked_order")).unwrap();
        std::fs::create_dir_all(&cache_dir).unwrap();

        std::fs::write(
            files_dir.join("liked_order/u1.json"),
            r#"{"ids":["a"]}"#,
        )
        .unwrap();
        std::fs::write(
            cache_dir.join("smb_tag_cache.json"),
            r#"{"smb://host/a.flac":{"size":10,"lastModifiedMs":20,"schemaVersion":1}}"#,
        )
        .unwrap();
        std::fs::write(
            files_dir.join("top_picks_v5.json"),
            r#"{"listener":"u1","day":"2026-12-29","picks":[],"revision":5}"#,
        )
        .unwrap();
        std::fs::write(
            files_dir.join("replay_heatmaps.json"),
            r#"{"version":1,"heats":{}}"#,
        )
        .unwrap();
        std::fs::write(
            files_dir.join("smart_analysis/12345_11.json"),
            r#"{"version":3,"bpm":120.0}"#,
        )
        .unwrap();
        // Unrelated .bak file must NEVER be deleted by migration cleanup.
        std::fs::write(files_dir.join("user_custom.lrc.bak"), "keep me").unwrap();

        let store = ReChordStore::open(dir.path().join("rechord.db")).unwrap();
        let r1 = migrate::migrate_legacy_json_dir(&store, &files_dir, Some(&cache_dir)).unwrap();
        assert_eq!(r1.failed_files, 0);
        assert_eq!(r1.migrated_files, 5);
        assert_eq!(r1.cleaned_backups, 0);

        assert!(store.get_kv_blob("top_picks", "v5").unwrap().is_some());
        assert!(store.get_kv_blob("replay_heatmaps", "v1").unwrap().is_some());
        assert!(store.get_kv_blob("smart_analysis", "12345_11").unwrap().is_some());
        assert!(files_dir.join("top_picks_v5.json.bak").exists());
        assert!(files_dir.join("replay_heatmaps.json.bak").exists());
        assert!(files_dir.join("smart_analysis/12345_11.json.bak").exists());
        assert!(cache_dir.join("smb_tag_cache.json.bak").exists());

        let completed_v3 = store.migration_completed_at("legacy_json_v3").unwrap().unwrap();

        // Backwards clock skew must not delete backups.
        let cleaned_skew = migrate::cleanup_expired_migration_backups_at(
            &store,
            &files_dir,
            Some(&cache_dir),
            completed_v3 - 60_000,
            migrate::BAK_RETENTION_MS,
        )
        .unwrap();
        assert_eq!(cleaned_skew, 0);
        assert!(files_dir.join("top_picks_v5.json.bak").exists());

        // Before 7 days (6 days later): backups stay intact.
        let cleaned_early = migrate::cleanup_expired_migration_backups_at(
            &store,
            &files_dir,
            Some(&cache_dir),
            completed_v3 + (6 * 24 * 60 * 60 * 1_000),
            migrate::BAK_RETENTION_MS,
        )
        .unwrap();
        assert_eq!(cleaned_early, 0);
        assert!(files_dir.join("top_picks_v5.json.bak").exists());

        // After 7 days: allowlisted .bak files deleted, empty legacy dirs removed, unrelated .bak kept.
        let cleaned_due = migrate::cleanup_expired_migration_backups_at(
            &store,
            &files_dir,
            Some(&cache_dir),
            completed_v3 + migrate::BAK_RETENTION_MS + 1_000,
            migrate::BAK_RETENTION_MS,
        )
        .unwrap();
        assert_eq!(cleaned_due, 5);
        assert!(!files_dir.join("top_picks_v5.json.bak").exists());
        assert!(!files_dir.join("replay_heatmaps.json.bak").exists());
        assert!(!files_dir.join("smart_analysis").exists());
        assert!(!files_dir.join("liked_order").exists());
        assert!(!cache_dir.join("smb_tag_cache.json.bak").exists());
        assert!(files_dir.join("user_custom.lrc.bak").exists());

        // Second cleanup pass is a clean no-op.
        let cleaned_again = migrate::cleanup_expired_migration_backups_at(
            &store,
            &files_dir,
            Some(&cache_dir),
            completed_v3 + migrate::BAK_RETENTION_MS + 2_000,
            migrate::BAK_RETENTION_MS,
        )
        .unwrap();
        assert_eq!(cleaned_again, 0);
    }

    #[test]
    fn upsert_local_tracks_batch_matches_replace_and_updates_fts_keys() {
        let dir = tempdir().unwrap();
        let store = ReChordStore::open(dir.path().join("rechord.db")).unwrap();
        let meta = LocalIndexMeta {
            source_key: "ALL_FOLDERS".to_string(),
            media_store_signature: None,
            cue_signature: String::new(),
            cue_expansion_json: None,
            updated_at_ms: 1,
        };
        let t1 = LocalTrackRecord {
            stable_key: "k1".to_string(),
            source_key: "ALL_FOLDERS".to_string(),
            title: "First Track".to_string(),
            artist: "Alpha".to_string(),
            album: "One".to_string(),
            album_artist: String::new(),
            genre: "Rock".to_string(),
            year: Some(2024),
            release_date_key: Some(20240101),
            duration_ms: 180_000,
            sample_rate_hz: Some(44100),
            bits_per_sample: Some(16),
            date_added_sec: Some(1),
            last_modified_ms: 100,
            size_bytes: 1000,
            folder_path: "/music/a".to_string(),
            cover_signature: String::new(),
            artwork_revision: 1,
            tag_schema_version: 1,
            song_json: r#"{"id":"k1","title":"First Track"}"#.to_string(),
        };
        let t2 = LocalTrackRecord {
            stable_key: "k2".to_string(),
            title: "Second Song".to_string(),
            artist: "Beta".to_string(),
            song_json: r#"{"id":"k2","title":"Second Song"}"#.to_string(),
            ..t1.clone()
        };
        store.replace_local_library(&meta, std::slice::from_ref(&t1), &[]).unwrap();
        let t1_updated = LocalTrackRecord {
            title: "Updated Track".to_string(),
            song_json: r#"{"id":"k1","title":"Updated Track"}"#.to_string(),
            ..t1
        };
        store
            .upsert_local_tracks_batch(&meta, &[t1_updated, t2], &[])
            .unwrap();

        assert_eq!(store.count_local_tracks("ALL_FOLDERS").unwrap(), 2);
        // Old title removed from FTS5, new title & inserted track both searchable.
        assert!(store
            .search_local_tracks_fts_keys("ALL_FOLDERS", "First", 20)
            .unwrap()
            .is_empty());
        assert_eq!(
            store
                .search_local_tracks_fts_keys("ALL_FOLDERS", "Updated", 20)
                .unwrap(),
            vec!["k1".to_string()]
        );
        assert_eq!(
            store
                .search_local_tracks_fts_keys("ALL_FOLDERS", "Beta", 20)
                .unwrap(),
            vec!["k2".to_string()]
        );
    }
}
