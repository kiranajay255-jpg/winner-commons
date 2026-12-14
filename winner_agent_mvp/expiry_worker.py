"""Host-owned periodic expiry, stopped and joined before releasing the home lock."""
import logging
import threading

from governance import now


class ExpiryWorker:
    def __init__(self, governance, interval=60):
        if interval <= 0: raise ValueError('interval must be positive')
        self.governance, self.interval = governance, interval
        self.event = threading.Event()
        self.thread = threading.Thread(target=self.run, name='winner-expiry', daemon=False)

    def start(self):
        self.thread.start()

    def stop(self):
        self.event.set()
        if self.thread.ident is not None: self.thread.join()

    def tick(self):
        try:
            return self.governance.expire_due()
        except Exception as exc:
            logging.exception('expiry task failed; transaction rolled back')
            try:
                with self.governance.transaction() as conn:
                    previous = self.governance.blob(conn,'expiry_status',{})
                    report=dict(checked_at=now(),last_success_at=previous.get('last_success_at',''),error=type(exc).__name__,outcome='failed')
                    self.governance.set_blob(conn,'expiry_status',report)
            except Exception:
                logging.exception('expiry failure status could not be persisted')
            return None

    def run(self):
        self.governance._maintenance_active = True
        try:
            while not self.event.is_set():
                self.tick()
                self.event.wait(self.interval)
        finally:
            self.governance._maintenance_active = False
