"""Backend verification against a throwaway PostgreSQL, the only delivered database.

Starts postgres in Docker on a loopback port, proves the delivery migrator applies the migration
chain and is repeatable, then runs Maven with the test-server environment that
PostgresTestDatabase reads. The container is removed afterwards.

  python3 scripts/test-server.py                               # mvn --batch-mode verify
  python3 scripts/test-server.py -Dtest=MemberLoginTest test   # any other Maven arguments
"""
import os, pathlib, secrets, subprocess, sys, time

ROOT = pathlib.Path(__file__).resolve().parents[1]
IMAGE = os.environ.get('WORKDSH_TEST_POSTGRES_IMAGE', 'postgres:16')

def run(command, **options):
    return subprocess.run(command, check=True, text=True, **options)

def main(maven_arguments):
    name = 'workdsh-test-postgres-' + secrets.token_hex(4)
    password = secrets.token_urlsafe(24)
    run(['docker', 'run', '-d', '--name', name, '--label', 'workdsh.test=server',
         '-e', 'POSTGRES_PASSWORD', '-p', '127.0.0.1::5432', IMAGE],
        env=dict(os.environ, POSTGRES_PASSWORD=password), stdout=subprocess.DEVNULL)
    try:
        # Over TCP: the image's first-start initialization server only listens on its socket.
        ready = ['docker', 'exec', name, 'pg_isready', '-q', '-h', '127.0.0.1', '-U', 'postgres']
        deadline = time.monotonic() + 120
        while subprocess.run(ready).returncode != 0:
            if time.monotonic() > deadline: raise RuntimeError('PostgreSQL startup timeout')
            time.sleep(.5)
        port = run(['docker', 'port', name, '5432/tcp'], stdout=subprocess.PIPE).stdout.split()[0].rsplit(':', 1)[1]

        psql = ['docker', 'exec', '-i', name, 'psql', '-X', '-q', '-v', 'ON_ERROR_STOP=1', '-U', 'postgres']
        run(psql + ['-c', 'create database migrator_check'])
        migration = run([sys.executable, str(ROOT/'scripts/migrate-postgres.py'), '--emit-sql'], stdout=subprocess.PIPE).stdout
        for _ in range(2):
            run(psql + ['-d', 'migrator_check'], input=migration, stdout=subprocess.DEVNULL)
        applied = run(psql + ['-d', 'migrator_check', '-At', '-c', 'select count(*) from workdsh_schema_history'],
                      stdout=subprocess.PIPE).stdout.strip()
        files = len(list((ROOT/'deploy/postgres/migrations').glob('V[0-9][0-9][0-9]__*.sql')))
        if applied != str(files): raise RuntimeError(f'Migrator recorded {applied} of {files} migrations')
        print(f'Delivery migrator applied {files} migrations and is repeatable', flush=True)

        env = dict(os.environ, WORKDSH_TEST_POSTGRES_URL=f'jdbc:postgresql://127.0.0.1:{port}/postgres',
                   WORKDSH_TEST_POSTGRES_USER='postgres', WORKDSH_TEST_POSTGRES_PASSWORD=password)
        return subprocess.run(['mvn', *(maven_arguments or ['--batch-mode', 'verify'])], cwd=ROOT/'server', env=env).returncode
    finally:
        subprocess.run(['docker', 'rm', '-f', '-v', name], stdout=subprocess.DEVNULL)

if __name__ == '__main__':
    sys.exit(main(sys.argv[1:]))
