REVOKE ALL ON DATABASE auth FROM PUBLIC;
REVOKE CREATE ON SCHEMA public FROM PUBLIC, auth_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA public REVOKE ALL ON TABLES FROM auth_app;
ALTER DEFAULT PRIVILEGES IN SCHEMA public REVOKE ALL ON SEQUENCES FROM auth_app;
REVOKE ALL ON migrations FROM auth_app;
CREATE TABLE users (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    username text UNIQUE NOT NULL CHECK(username ~ '^[a-z0-9_.-]{1,64}$'),
    password_hash text NOT NULL CHECK(password_hash LIKE '$argon2id$%'),
    active boolean NOT NULL DEFAULT true,
    created timestamptz NOT NULL DEFAULT now(),
    changed timestamptz NOT NULL DEFAULT now()
);
CREATE TABLE applications(code text PRIMARY KEY, enabled boolean NOT NULL DEFAULT true);
INSERT INTO applications VALUES ('loop');
CREATE TABLE app_access (
    principal uuid REFERENCES users, app text REFERENCES applications,
    approved boolean NOT NULL, granted timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY(principal,app)
);
CREATE UNIQUE INDEX single_owner ON app_access(app) WHERE approved AND app='loop';
CREATE TABLE sessions (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    digest bytea UNIQUE NOT NULL CHECK(octet_length(digest)=32),
    principal uuid NOT NULL, app text NOT NULL,
    FOREIGN KEY(principal,app) REFERENCES app_access,
    created timestamptz NOT NULL DEFAULT now(),
    expires timestamptz NOT NULL DEFAULT now()+interval '30 days',
    revoked timestamptz
);
CREATE INDEX session_owner ON sessions(principal,app);
CREATE INDEX expiration ON sessions(expires);
CREATE TABLE login_limits(bucket integer PRIMARY KEY CHECK(bucket BETWEEN 0 AND 131071),
    started timestamptz NOT NULL, attempts integer NOT NULL);
GRANT SELECT(version) ON migrations TO auth_app;
GRANT SELECT(id,username,password_hash,active), UPDATE(password_hash,changed) ON users TO auth_app;
GRANT SELECT ON applications, app_access, sessions, login_limits TO auth_app;
GRANT INSERT(digest,principal,app), UPDATE(revoked) ON sessions TO auth_app;
GRANT INSERT, UPDATE ON login_limits TO auth_app;
