CREATE TABLE users (
    id VARCHAR(64) PRIMARY KEY,
    username VARCHAR(64) NOT NULL UNIQUE,
    email VARCHAR(160) NOT NULL UNIQUE,
    password_hash VARCHAR(120) NOT NULL,
    role VARCHAR(32) NOT NULL DEFAULT 'USER',
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL
);

CREATE TABLE tracks (
    id VARCHAR(64) PRIMARY KEY,
    owner_id VARCHAR(64) NOT NULL,
    title VARCHAR(255) NOT NULL,
    artist VARCHAR(255) NOT NULL,
    album VARCHAR(255) NOT NULL,
    album_artist VARCHAR(255) NOT NULL,
    genre VARCHAR(128) NOT NULL DEFAULT '',
    track_number INT NOT NULL DEFAULT 0,
    release_year INT NOT NULL DEFAULT 0,
    duration_ms BIGINT NOT NULL DEFAULT 0,
    format VARCHAR(16) NOT NULL DEFAULT 'MP3',
    bitrate_kbps INT NOT NULL DEFAULT 0,
    sample_rate_hz INT NOT NULL DEFAULT 44100,
    file_path VARCHAR(1024) NOT NULL,
    file_size_bytes BIGINT NOT NULL DEFAULT 0,
    content_hash VARCHAR(128),
    cover_art_path VARCHAR(1024),
    added_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    CONSTRAINT fk_tracks_owner FOREIGN KEY (owner_id) REFERENCES users(id) ON DELETE CASCADE
);

CREATE INDEX idx_tracks_owner ON tracks(owner_id);
CREATE INDEX idx_tracks_hash ON tracks(owner_id, content_hash);

CREATE TABLE playlists (
    id VARCHAR(64) PRIMARY KEY,
    owner_id VARCHAR(64) NOT NULL,
    name VARCHAR(255) NOT NULL,
    description VARCHAR(1000) NOT NULL DEFAULT '',
    track_ids_json TEXT NOT NULL,
    created_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    deleted_at BIGINT,
    CONSTRAINT fk_playlists_owner FOREIGN KEY (owner_id) REFERENCES users(id) ON DELETE CASCADE
);

CREATE INDEX idx_playlists_owner ON playlists(owner_id);

CREATE TABLE liked_tracks (
    id VARCHAR(140) PRIMARY KEY,
    user_id VARCHAR(64) NOT NULL,
    track_id VARCHAR(64) NOT NULL,
    liked_at BIGINT NOT NULL,
    updated_at BIGINT NOT NULL,
    deleted_at BIGINT,
    CONSTRAINT fk_liked_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
    CONSTRAINT uq_liked_user_track UNIQUE (user_id, track_id)
);

CREATE INDEX idx_liked_user ON liked_tracks(user_id);

CREATE TABLE playback_history (
    id VARCHAR(64) PRIMARY KEY,
    user_id VARCHAR(64) NOT NULL,
    track_id VARCHAR(64) NOT NULL,
    played_at BIGINT NOT NULL,
    CONSTRAINT fk_history_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
);

CREATE INDEX idx_history_user_played ON playback_history(user_id, played_at DESC);

CREATE TABLE playback_state (
    user_id VARCHAR(64) PRIMARY KEY,
    current_track_id VARCHAR(64),
    queue_track_ids_json TEXT NOT NULL,
    position_ms BIGINT NOT NULL DEFAULT 0,
    shuffle_enabled BOOLEAN NOT NULL DEFAULT FALSE,
    repeat_mode VARCHAR(16) NOT NULL DEFAULT 'OFF',
    volume REAL NOT NULL DEFAULT 0.85,
    updated_at BIGINT NOT NULL,
    device_id VARCHAR(128) NOT NULL DEFAULT '',
    CONSTRAINT fk_state_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
);
