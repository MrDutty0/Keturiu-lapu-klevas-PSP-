# BUS APP
## Usage
### Backend
To run backend app run
```bash
./backend/gradlew -p ./backend/ build
./backend/gradlew -p ./backend/ run
```

## Development
### Backend
To test run
```bash
./backend/gradlew -p ./backend/ test
```

## CI
GitHub Actions (`.github/workflows/ci.yml`) runs on every pull request to `main` and after every merge.

| Check | Runs | Run it locally |
| :-- | :-- | :-- |
| `backend` | compile + tests | `./backend/gradlew -p ./backend/ build` |
| `android` | debug APK + unit tests | `cd "Trafik app" && ./gradlew assembleDebug testDebugUnitTest` |

If a check fails, open the run in the PR's *Checks* tab; the test report is attached as an artifact.
