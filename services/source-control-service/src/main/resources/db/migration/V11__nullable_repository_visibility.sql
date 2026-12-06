-- V11: Allow NULL repository visibility so unverified webhook/fallback states render as Unknown rather than fabricating Private/Public.
ALTER TABLE repositories ALTER COLUMN is_private DROP DEFAULT;
ALTER TABLE repositories ALTER COLUMN is_private DROP NOT NULL;
