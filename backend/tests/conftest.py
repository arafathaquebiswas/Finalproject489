import pytest

from .helpers import build_world


@pytest.fixture
def world(db):
    return build_world()


@pytest.fixture(autouse=True)
def _run_on_commit_hooks(django_capture_on_commit_callbacks):
    """Tests run in a transaction that is rolled back, so on-commit hooks (live updates)
    would never fire; this runs them so their code paths are exercised too."""
    with django_capture_on_commit_callbacks(execute=True):
        yield
