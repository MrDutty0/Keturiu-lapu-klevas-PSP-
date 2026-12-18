# BUS APP
## Usage
### Backend
To run backend app run
```bash
./backend/gradlew -p ./backend/ build
./backend/gradlew -p ./backend/ run
```
The app's endpoints are under `/v1` (see `backend/src/main/kotlin/api/AppApi.kt`).

### Android app
Two flavors, which can be installed side by side:

| Flavor | Data |
| :-- | :-- |
| `live` (app name "TrafiK") | the backend at `http://10.0.2.2:8080/v1`, i.e. the computer running the emulator |
| `demo` (app name "TrafiK Demo") | built-in sample data and the recorded ride |

```bash
cd "Trafik app"
./gradlew installLiveDebug installDemoDebug
```
In Android Studio pick the flavor in *Build Variants*. On a phone, pass the computer's address: `./gradlew installLiveDebug -PapiBaseUrl=http://<computer IP>:8080/v1`.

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
| `android` | debug APK + unit tests | `cd "Trafik app" && ./gradlew assembleDebug testLiveDebugUnitTest` |

If a check fails, open the run in the PR's *Checks* tab; the test report is attached as an artifact.
