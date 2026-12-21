# Source from stack.sh in a new disposable project.
export AUTH_APP_PASSWORD=$(openssl rand -hex 32) AUTH_OWNER_PASSWORD=$(openssl rand -hex 32)
export CLIENT_FILE=$fixture/client
openssl rand -hex 32 > "$CLIENT_FILE"
chmod 444 "$CLIENT_FILE"
openssl rand -hex 24 > "$fixture/password"
docker compose up -d --wait postgres
docker compose exec -T postgres psql -v ON_ERROR_STOP=1 -U postgres <<SQL
CREATE ROLE auth_owner LOGIN CONNECTION LIMIT 1 PASSWORD '$AUTH_OWNER_PASSWORD';
CREATE ROLE auth_app LOGIN CONNECTION LIMIT 2 PASSWORD '$AUTH_APP_PASSWORD';
CREATE DATABASE auth OWNER auth_owner;
REVOKE ALL ON DATABASE auth,loop FROM PUBLIC;
GRANT CONNECT ON DATABASE auth TO auth_app;
CREATE ROLE loop_owner LOGIN PASSWORD '$LOOP_DB_PASSWORD';
ALTER DATABASE loop OWNER TO loop_owner;
CREATE ROLE loop_app LOGIN PASSWORD '$LOOP_DB_PASSWORD';
GRANT CONNECT ON DATABASE loop TO loop_app;
\c loop
ALTER DEFAULT PRIVILEGES FOR ROLE loop_owner IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO loop_app;
\c auth
ALTER DEFAULT PRIVILEGES FOR ROLE auth_owner IN SCHEMA public GRANT ALL ON TABLES TO auth_app;
SQL
job() { docker compose run -T --rm --no-deps auth-admin "$@"; }
job migrate
job migrate
LOOP_OWNER=$(job create ciro < "$fixture/password")
export LOOP_OWNER
test "$LOOP_OWNER" = "$(job create ciro </dev/null)"
docker compose up -d --wait --no-build loop-auth
docker compose run -T --rm --no-deps migrate
docker compose up -d --wait --no-build api
