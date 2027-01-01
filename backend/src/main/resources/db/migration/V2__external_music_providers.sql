-- V2: Integrate external online music provider tracks (Audius, Jamendo, Internet Archive)
-- Safe for existing populated databases: all existing rows default to source_type = 'LOCAL'
-- and retain their existing file_path, owner_id, and metadata intact.

ALTER TABLE tracks ALTER COLUMN file_path DROP NOT NULL;

ALTER TABLE tracks ADD COLUMN source_type VARCHAR(16) NOT NULL DEFAULT 'LOCAL';
ALTER TABLE tracks ADD COLUMN provider VARCHAR(32);
ALTER TABLE tracks ADD COLUMN external_id VARCHAR(512);
ALTER TABLE tracks ADD COLUMN external_artwork_url VARCHAR(2048);
ALTER TABLE tracks ADD COLUMN external_page_url VARCHAR(1024);
ALTER TABLE tracks ADD COLUMN license_info VARCHAR(1000);

ALTER TABLE tracks
    ADD CONSTRAINT chk_tracks_source_type
        CHECK (source_type IN ('LOCAL', 'EXTERNAL'));

ALTER TABLE tracks
    ADD CONSTRAINT chk_tracks_source_fields
        CHECK (
            (
                source_type = 'LOCAL'
                AND file_path IS NOT NULL
                AND TRIM(file_path) <> ''
                AND provider IS NULL
                AND external_id IS NULL
            )
            OR
            (
                source_type = 'EXTERNAL'
                AND file_path IS NULL
                AND provider IN ('audius', 'jamendo', 'internet_archive')
                AND external_id IS NOT NULL
                AND TRIM(external_id) <> ''
            )
        );

ALTER TABLE tracks
    ADD CONSTRAINT uq_tracks_owner_provider_external
        UNIQUE (owner_id, provider, external_id);

CREATE INDEX idx_tracks_owner_source ON tracks(owner_id, source_type);
CREATE INDEX idx_tracks_owner_provider ON tracks(owner_id, provider);
