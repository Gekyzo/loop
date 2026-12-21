CREATE TABLE items(id text PRIMARY KEY, stamp bigint NOT NULL, body jsonb NOT NULL);
DO $$
BEGIN
    IF current_user = 'loop_owner' THEN
        REVOKE CREATE ON SCHEMA public FROM PUBLIC, loop_app;
        GRANT USAGE ON SCHEMA public TO loop_app;
        ALTER DEFAULT PRIVILEGES IN SCHEMA public REVOKE DELETE ON TABLES FROM loop_app;
        REVOKE ALL ON items, migrations FROM loop_app;
        GRANT SELECT ON migrations TO loop_app;
        GRANT SELECT, INSERT, UPDATE ON items TO loop_app;
    END IF;
END $$;
