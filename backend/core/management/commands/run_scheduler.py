# ========================================================================
# BACKGROUND JOBS START
# ========================================================================
"""Background jobs, run as a separate process next to the web server.

    python manage.py run_scheduler            # loop every 15 seconds
    python manage.py run_scheduler --once     # one pass (cron, tests)

Jobs: meeting reminders, unanswered calls -> missed calls, push notification sending
and retries, and overdue hazard alerts. Each job is idempotent, so running two
schedulers or restarting one never sends anything twice.
"""

import logging
import time

from django.core.management.base import BaseCommand
from django.db import close_old_connections
from django.utils import timezone

log = logging.getLogger("safestitch.scheduler")


def run_once(now=None) -> dict:
    from comms.calls import expire_ringing
    from crm.meetings import send_reminders
    from notify.push import process_push
    from safety.services import notify_overdue

    now = now or timezone.now()
    results = {}
    for name, job in (
        ("meeting_reminders", lambda: send_reminders(now)),
        ("missed_calls", lambda: expire_ringing(now)),
        ("overdue_hazards", lambda: notify_overdue(now)),
        ("push", lambda: process_push(now=now)),
    ):
        try:
            results[name] = job()
        except Exception:  # one failing job must not stop the others
            log.exception("Scheduler job %s failed", name)
            results[name] = "failed"
    return results


class Command(BaseCommand):
    help = "Run background jobs: meeting reminders, missed calls, push delivery and overdue hazards."

    def add_arguments(self, parser):
        parser.add_argument("--once", action="store_true", help="Run every job once and exit.")
        parser.add_argument("--interval", type=int, default=15, help="Seconds between passes (default 15).")

    def handle(self, *args, once=False, interval=15, **options):
        if once:
            self.stdout.write(str(run_once()))
            return
        self.stdout.write(f"Scheduler running every {interval}s. Stop with Ctrl+C.")
        while True:
            close_old_connections()
            results = run_once()
            if any(v not in (0, None, {}) for v in results.values()):
                log.info("Scheduler pass: %s", results)
            time.sleep(max(interval, 1))

# ========================================================================
# BACKGROUND JOBS END
# ========================================================================
