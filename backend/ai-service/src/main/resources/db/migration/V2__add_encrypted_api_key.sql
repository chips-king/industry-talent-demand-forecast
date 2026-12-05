ALTER TABLE model_config_version
    ADD COLUMN api_key_ciphertext TEXT NULL COMMENT 'AES-256-GCM encrypted LLM API key (v1:<base64(iv||ct||tag)>)' AFTER state_code,
    ADD COLUMN api_key_masked VARCHAR(32) NULL COMMENT 'Write-time masked hint for display only' AFTER api_key_ciphertext;
