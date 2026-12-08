-- Only for a new local cluster. Supply the four passwords through environment variables.
\set ON_ERROR_STOP on
\getenv app_pw DB_APP_PASSWORD
\getenv manager_pw DB_MANAGER_PASSWORD
\getenv warehouse_pw DB_WAREHOUSE_PASSWORD
\getenv backup_pw DB_BACKUP_PASSWORD
BEGIN;
CREATE ROLE qor_app LOGIN PASSWORD :'app_pw';
CREATE ROLE qor_manager LOGIN PASSWORD :'manager_pw';
CREATE ROLE qor_warehouse LOGIN PASSWORD :'warehouse_pw';
CREATE ROLE qor_backup LOGIN PASSWORD :'backup_pw';
COMMIT;
