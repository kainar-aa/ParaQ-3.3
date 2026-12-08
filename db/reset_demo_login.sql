\set ON_ERROR_STOP on
BEGIN;
UPDATE users SET password_hash='$2y$10$GfZu4lbP1yBKWVAzzK3vsuzVG/I7AWdPchd3YtR5xZoYBW3MVynEK', active=true, auth_version=auth_version+1 WHERE username='manager' AND role='MANAGER';
UPDATE users SET password_hash='$2y$10$Ns/ABxTxQXqbNhVQAvAsdubbSSSKxncKllLpb8JowuHPN3UKCoWIm', active=true, auth_version=auth_version+1 WHERE username='warehouse' AND role='WAREHOUSE';
COMMIT;
