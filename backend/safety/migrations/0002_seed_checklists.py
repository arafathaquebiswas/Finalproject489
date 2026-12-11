"""Version 1 of the fire and electrical checklists. Later versions are added by new
migrations; existing versions are never changed because inspections refer to them."""

from django.db import migrations

from safety.checklists import SEED


def create(apps, schema_editor):
    ChecklistVersion = apps.get_model("safety", "ChecklistVersion")
    for category, version, title, items in SEED:
        ChecklistVersion.objects.get_or_create(
            category=category, version=version, defaults={"title": title, "items": items, "is_current": True}
        )


def remove(apps, schema_editor):
    ChecklistVersion = apps.get_model("safety", "ChecklistVersion")
    ChecklistVersion.objects.filter(version=1, inspections__isnull=True).delete()


class Migration(migrations.Migration):
    dependencies = [("safety", "0001_initial")]
    operations = [migrations.RunPython(create, remove)]
