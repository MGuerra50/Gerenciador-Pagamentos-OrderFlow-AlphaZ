import argparse
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import time
import urllib.error
import urllib.request
import uuid


ROOT = Path(__file__).resolve().parents[1]


def request(base, method, path, expected, body=None, token=None, key=None):
    headers = {"Accept": "application/json"}
    if token:
        headers["Authorization"] = "Bearer " + token
    if key:
        headers["Idempotency-Key"] = key
    data = None
    if body is not None:
        data = json.dumps(body).encode("utf-8")
        headers["Content-Type"] = "application/json"
    try:
        response = urllib.request.urlopen(urllib.request.Request(base + path, data, headers, method=method), timeout=45)
    except urllib.error.HTTPError as error:
        response = error
    with response:
        raw = response.read()
        if response.status != expected:
            raise AssertionError(f"{method} {path}: esperado {expected}, recebido {response.status}")
        value = json.loads(raw) if raw else None
        return value, raw, response.headers


def verify(no_build):
    cache = ROOT / ".maven-cache"
    cache.mkdir(exist_ok=True)
    project = "orderflow-smoke-" + uuid.uuid4().hex[:12]
    if not re.fullmatch(r"orderflow-smoke-[a-f0-9]{12}", project):
        raise RuntimeError("Projeto temporário inválido.")
    with tempfile.TemporaryDirectory(prefix="smoke-", dir=cache) as temporary:
        directory = Path(temporary).resolve()
        if not directory.is_relative_to(cache.resolve()):
            raise RuntimeError("Diretório temporário fora do workspace.")
        if shutil.which("java"):
            prepare = ["java", "scripts/PrepareLocal.java", str(directory)]
        else:
            prepare = ["bash", "scripts/setup.sh", str(directory)]
        subprocess.run(prepare, cwd=ROOT, check=True)
        environment = os.environ.copy()
        for line in (directory / ".env").read_text(encoding="utf-8").splitlines():
            if line and not line.startswith("#"):
                name, value = line.split("=", 1)
                environment[name] = value
        environment.update(API_PORT="0", POSTGRES_PORT="0", JWT_ISSUER="https://orderflow.smoke",
                           JWT_PRIVATE_KEY_FILE=str(directory / ".secrets/jwt-private.pem"),
                           JWT_PUBLIC_KEY_FILE=str(directory / ".secrets/jwt-public.pem"),
                           SIMULATOR_CHARGE_APPROVED="true", SIMULATOR_REFUND_APPROVED="true")
        prefix = ["docker", "compose", "--project-name", project, "--env-file", str(directory / ".env"),
                  "--file", str(ROOT / "compose.yaml")]

        def compose(*arguments, capture=False, extra_environment=None, check=True):
            return subprocess.run(prefix + list(arguments), cwd=ROOT, env=extra_environment or environment,
                                  text=True, check=check, stdout=subprocess.PIPE if capture else None)

        def address():
            port = compose("port", "api", "8080", capture=True).stdout.strip().rsplit(":", 1)[1]
            return "http://127.0.0.1:" + port

        try:
            compose("up", "--detach", "--wait", "--wait-timeout", "180", "--no-build" if no_build else "--build")
            base = address()
            request(base, "GET", "/actuator/health/readiness", 200)
            bootstrap_environment = environment.copy()
            admin_password = "Admin-" + uuid.uuid4().hex
            bootstrap_environment.update(ORDERFLOW_BOOTSTRAP_NAME="Admin smoke", ORDERFLOW_BOOTSTRAP_EMAIL="admin@example.com",
                                         ORDERFLOW_BOOTSTRAP_PASSWORD=admin_password)
            compose("run", "--rm", "--no-deps", "-e", "ORDERFLOW_BOOTSTRAP_NAME", "-e", "ORDERFLOW_BOOTSTRAP_EMAIL",
                    "-e", "ORDERFLOW_BOOTSTRAP_PASSWORD", "api", "--spring.profiles.active=bootstrap-admin",
                    "--spring.main.web-application-type=none", capture=True, extra_environment=bootstrap_environment)
            admin = request(base, "POST", "/api/v1/auth/login", 200,
                            {"email": "admin@example.com", "password": admin_password})[0]["accessToken"]
            password = "Customer-" + uuid.uuid4().hex
            customer = {"name": "Cliente smoke", "email": "customer@example.com", "password": password}
            request(base, "POST", "/api/v1/users", 400, dict(customer, role="ADMIN"))
            registered = request(base, "POST", "/api/v1/users", 201, customer)[0]
            assert registered["role"] == "CUSTOMER"
            token = request(base, "POST", "/api/v1/auth/login", 200,
                            {"email": customer["email"], "password": password})[0]["accessToken"]
            request(base, "GET", "/api/v1/orders", 401)
            request(base, "GET", "/api/v1/admin/products", 403, token=token)
            product = request(base, "POST", "/api/v1/admin/products", 201, {"name": "Produto smoke", "price": 10}, admin)[0]["id"]
            stock_path = "/api/v1/admin/products/" + product + "/stock"
            request(base, "POST", stock_path + "/additions", 200, {"quantity": 3}, admin)
            body = {"items": [{"productId": product, "quantity": 2}]}
            key = str(uuid.uuid4())
            purchase, original, headers = request(base, "POST", "/api/v1/orders", 201, body, token, key)
            assert purchase["order"]["status"] == "CONFIRMED" and purchase["payment"]["status"] == "APPROVED"
            assert headers["Idempotency-Replayed"] == "false"
            order_path = headers["Location"]
            replay = request(base, "POST", "/api/v1/orders", 201, body, token, key)
            assert replay[1] == original and replay[2]["Idempotency-Replayed"] == "true"
            request(base, "POST", "/api/v1/orders", 409, {"items": [{"productId": product, "quantity": 1}]}, token, key)
            request(base, "PUT", "/api/v1/admin/products/" + product, 200, {"name": "Preço novo", "price": 25}, admin)
            request(base, "DELETE", "/api/v1/admin/products/" + product, 204, token=admin)
            canceled = request(base, "POST", order_path + "/cancel", 200, token=token)[0]
            assert canceled["order"]["status"] == "CANCELED" and canceled["refund"]["amount"] == 20
            request(base, "POST", order_path + "/cancel", 200, token=token)
            assert request(base, "POST", "/api/v1/orders", 201, body, token, key)[1] == original
            assert request(base, "GET", stock_path, 200, token=admin)[0]["availableQuantity"] == 3
            compose("stop", "api", "postgres")
            compose("rm", "--force", "api", "postgres")
            compose("up", "--detach", "--wait", "--wait-timeout", "180", "--no-build")
            base = address()
            token = request(base, "POST", "/api/v1/auth/login", 200,
                            {"email": customer["email"], "password": password})[0]["accessToken"]
            assert request(base, "GET", order_path, 200, token=token)[0]["status"] == "CANCELED"
            assert request(base, "GET", order_path + "/refunds", 200, token=token)[0]["totalElements"] == 1
            assert request(base, "POST", "/api/v1/orders", 201, body, token, key)[1] == original
            compose("stop", "postgres")
            readiness = request(base, "GET", "/actuator/health/readiness", 503)[0]
            assert set(readiness) == {"status"}
            assert request(base, "GET", "/actuator/health/liveness", 200)[0]["status"] == "UP"
            compose("up", "--detach", "--wait", "--wait-timeout", "90", "postgres")
            deadline = time.monotonic() + 90
            while True:
                try:
                    request(base, "GET", "/actuator/health/readiness", 200)
                    break
                except (AssertionError, urllib.error.URLError):
                    if time.monotonic() >= deadline:
                        raise
                    time.sleep(1)
            counts = compose("exec", "-T", "postgres", "psql", "-U", environment["POSTGRES_USER"], "-d", environment["POSTGRES_DB"],
                             "-At", "-c", "SELECT (SELECT count(*) FROM orders), (SELECT count(*) FROM payments), "
                             "(SELECT count(*) FROM refunds), (SELECT count(*) FROM purchase_requests)", capture=True).stdout.strip()
            assert counts == "1|1|1|1"
            print(json.dumps({"purchase": 201, "replay": "identical", "refunds": 1, "stock": 3,
                              "recreated_containers_preserved_data": True, "readiness_without_database": 503,
                              "liveness_without_database": 200, "readiness_recovered": 200}))
        except Exception:
            compose("logs", "--no-color", "--tail", "60", "api", check=False)
            raise
        finally:
            compose("down", "--volumes", "--remove-orphans")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Validação isolada da V1; cria e remove apenas seu projeto/volume temporário.")
    parser.add_argument("--no-build", action="store_true", help="Usar a imagem orderflow-api:local já construída.")
    verify(parser.parse_args().no_build)
