# Contributing to PPodcast

Keep subscriptions, downloads and playback under the listener's control.
Offline mode must stop background requests as well as streaming. Check the
[threat model](docs/THREAT_MODEL.md) and [dependency policy](docs/DEPENDENCY_POLICY.md)
when changing feed handling, playback or networking.

## PlainApps guidance

Start with the [PlainApps principles](https://github.com/jnesew/plainapps_meta#principles).
Follow this app's requirements where they differ from the shared defaults.

- [Development](https://github.com/jnesew/plainapps_meta/blob/main/docs/development.md) covers UI feedback, dependencies and testing.
- [Android support and access](https://github.com/jnesew/plainapps_meta/blob/main/docs/android.md) covers compatibility, permissions and networking.
- [Versioning and releases](https://github.com/jnesew/plainapps_meta/blob/main/docs/releases.md) covers version numbers, release notes and changelogs.
- [Project register](https://github.com/jnesew/plainapps_meta/blob/main/docs/projects.md) lists app-specific settings and planned changes.

## Before submitting

Follow [Build and test](docs/BUILDING.md). For network changes, test both
successful requests and failures, including switching to Offline mode.
Use synthetic feeds. Omit private URLs, credentials and listening history.
Follow [Security reporting](SECURITY.md) for vulnerabilities.

Keep the change focused. Describe the effect on users, any new permissions
or dependencies, and what you tested. For documentation edits, check the
links and review the diff. Agent instructions are in [AGENTS.md](AGENTS.md).
