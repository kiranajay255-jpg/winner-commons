# Winner Commons

[0.50.2 maintenance release](docs/mobile-0502.md) addresses catch-up scheduling, notification channel checks and new unread messages when counts stay constant.

[0.50.1 maintenance release](docs/mobile-0501.md) fixes job cancellation, read cursors, chat recovery and rotation.

[Android and web 0.50.0](docs/mobile-050.md) adds native discussions and chat, encrypted drafts, sync recovery and workspace unread counts. Vendor delivery still requires provider enrollment.

[Android and web 0.49.0 pilot](docs/mobile-049.md) adds account-scoped device activity, learning links and shortcuts for forums and group chat. Native vendor delivery is pending provider setup.

[Android and web 0.48.0 pilot](docs/mobile-048.md) adds encrypted draft recovery, persistent jobs, opt-in Web Push and a responsive dashboard. [Android 0.47.0 pilot](docs/mobile-047.md) adds more offline editors, live sessions, private notifications and conflict review. [Android 0.46.0 pilot](docs/mobile-046.md) adds account-scoped drafts, a retryable outbox, device messages and resumable file transfers. [Android 0.45.0 pilot](docs/mobile-045.md) adds an account workspace, encrypted offline views, scheduled refresh and attachment caching.

[Android 0.44.0 pilot](docs/mobile-044.md) adds optional local session resumption, foreground encrypted deltas, review history and opt-in backups.

[Android 0.43.0 pilot](docs/mobile-043.md) adds optional biometric vault unlock, manual encrypted snapshot exchange and a quieter focus view.

[Android 0.42.0 pilot](docs/mobile-042.md) adds local suggestions, quick navigation, reversible message gestures and a focus view with optional ambient sound.

[Android 0.41.0 pilot](docs/mobile-041.md) adds a compact home, opt-in one-shot scheduled drafts, recurring checks, peer status and trip playback.

[Android 0.40.0 pilot](docs/mobile-040.md) adds a unified local inbox, peer dashboard, scheduled workflow checks and interactive great-circle routes.

[Android 0.39.0 pilot](docs/mobile-039.md) adds opt-in event-driven peer sync for paired devices, draggable home components, annual travel achievements and privacy-aware profile pages.

[Android 0.38.0 pilot](docs/mobile-038.md) adds workflow templates, per-run approval, encrypted backups to a user-selected sync folder, an interactive globe, portfolio covers and home layout controls.

[Android 0.37.0 pilot](docs/mobile-037.md) adds reusable workflows, automatic local personal snapshots, three flight environments and portfolio themes.

[Android 0.36.0 pilot](docs/mobile-036.md) adds supervised planning, review and revision, a perspective flight view, offline HTML portfolios and incremental local study snapshots.

[Android 0.35.0 pilot](docs/mobile-035.md) adds selective portfolio export, simulated weather, flight souvenirs, home layouts and a unified personal vault with category-level restore.

[Android 0.34.0 pilot](docs/mobile-034.md) adds focus journeys, yearly reports, contribution records and opt-in imports of new items.

[Android 0.33.0 pilot](docs/mobile-033.md) adds a daily briefing, flight timer, optional dashboard counts, personal archives and reviewed actions.

[Android 0.32.0 pilot](docs/mobile-032.md) adds a launcher widget, opt-in follow-up context, paired sync and daily recovery points.

[Android 0.31.1 pilot](docs/mobile-0311.md) adds recovery snapshots, safer sync acknowledgments and clearer model errors.

[中文](README.md) · [Project history](docs/history.md) · [Contributing](CONTRIBUTING.md)

A local workspace for student clubs, labs and small teams that need to keep projects moving as people rotate out. Connect a project to its owner, next deliverable, review criteria and competition deadline. Keep evidence for decisions and point adjustments. Retrieve approved knowledge before drafting an answer.

![Project cards in the synthetic studio](docs/assets/projects.png)

## Try it locally

Use Python 3.12. Extract the source, open its root in a terminal and run the following on macOS or Linux.

```sh
python3.12 -m venv .venv
.venv/bin/python -m pip install -r requirements.txt
.venv/bin/python run.py --demo
```

On Windows use `python -m venv .venv`, then replace `.venv/bin/python` with `.\.venv\Scripts\python.exe`. Open http://127.0.0.1:8080/ and sign in as `admin` using the random password printed in the terminal. Keep it private. The interface is primarily in Chinese.

Open **项目管理** (Projects) and locate **纸桥实验室** (Paper Bridge Lab). Under **任务与工单** (Tasks and tickets), check the acceptance criteria for the load test. **比赛管理** shows a synthetic competition. Stop with Ctrl+C. Demo records are temporary. Omit `--demo` to create a persistent, empty workspace under `~/.winner-commons`. Set `COMMONS_HOME` to a separate empty directory to keep organizations apart.

## Scope and trust

The reference entry point runs on loopback. Keep it off the public internet. Database files, logs and exports may contain private data. Do not commit them. The demo clears external model settings. For a persistent workspace, enable a compatible service only after reviewing data sharing, using the three `COMMONS_AI_*` variables in [.env.example](.env.example). The example file is not loaded automatically.

The Python and SQLite application lives in [winner_agent_mvp](winner_agent_mvp). [Android](winner_android) features [workspace retrieval, optional model requests, photo flashcards and encrypted backups](docs/mobile-031.md), [course reading, practice exams and peer delta sync](docs/mobile-030.md), [spaced review, a knowledge graph and encrypted timetable exchange](docs/mobile-029.md), [campus scheduling, availability matching and local notes](docs/mobile-028.md), a [combined agenda and native focus timer](docs/mobile-027.md), [workflows and native form editing](docs/mobile-026.md), [native record details and quick creation](docs/mobile-025.md), a [four-tab workspace](docs/mobile-024.md) with an optional classic layout and includes local operations and peer collaboration. The [Swift prototype](winner_ios) adds a fixed-group chat and read-only assignment preview with an optional single-group Keychain bookmark pending Apple validation. See [device trust and Windows control center](docs/mobile-023.md), [nearby device discovery in 0.22.0](docs/mobile-022.md), the [Android 0.21.0 sync guide](docs/mobile-021.md) and the [Android 0.20.0 guide for offline follow-ups, citations and home layouts](docs/mobile-020.md). The [public site template](winner-official-demo) is independent of the private workspace. No production databases, original deployment history, photos or signing keys are included.

Winner Commons grew out of real organizational needs at Winner 青创社. It was developed collaboratively by @kiranajay255-jpg and @LingXianKe. OpenAI GPT assisted with design, implementation, testing, troubleshooting and documentation. The runtime does not require a GPT account.

[Runbook](docs/start.md) · [Governance playbook](docs/practice.md) · [Architecture](docs/development.md) · [Mobile builds](docs/mobile.md) · [Security](SECURITY.md) · [MIT License](LICENSE) · [Third-party notices](THIRD_PARTY.md)
