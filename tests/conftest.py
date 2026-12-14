import io

import pytest
from fastapi.testclient import TestClient
from PIL import Image

from hookmill_server.app import create_app
from hookmill_server.config import Settings

API = "/api/v1"
ACCOUNT = {"email": "you@example.com", "password": "correct-demo-password"}


@pytest.fixture
def app(tmp_path):
    return create_app(Settings(data=tmp_path / "data", ai=False, run_background=False, max_upload_mb=1))


@pytest.fixture
def client(app):
    with TestClient(app) as c:
        assert c.post(API + "/auth/register", json=ACCOUNT).status_code == 200
        c.headers["X-Hookmill"] = "1"
        yield c


@pytest.fixture
def runner(client):
    raw = client.post(API + "/keys", json={"name": "test runner"}).json()["token"]
    client.headers["Authorization"] = "Bearer " + raw
    return client


@pytest.fixture
def png():
    out = io.BytesIO()
    Image.new("RGB", (40, 30), "#EDE35B").save(out, "PNG")
    return out.getvalue()
