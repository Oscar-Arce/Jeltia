# Jeltia — Cloudflare Tunnel + AI Analysis Integration Plan

## Overview

Replace the port-forwarding / Nginx TLS approach with a **Cloudflare Tunnel** so the
Rust backend is reachable from any network without router access. Then wire the Android
app to send PDFs to the backend and display the extracted medicines and treatments in a
bottom sheet dialog on the PDF Library screen.

No changes are made to the watsonx.ai pipeline — it already works correctly.

---

## Sub-Task 1 — Install and persist the Cloudflare Tunnel on the VM

**Intent**
Install `cloudflared`, start it pointing at `http://127.0.0.1:3000`, capture the
assigned public HTTPS URL, and install it as a systemd service so it restarts
automatically with the VM.

**Expected Outcomes**
- `cloudflared` is installed on the Debian VM
- Running `curl https://<tunnel-url>/health` from any network returns `{"status":"ok"}`
- The tunnel restarts automatically on reboot via a systemd unit

**Todo List**
1. Download and install the cloudflared `.deb` package
2. Run a temporary tunnel to confirm connectivity and capture the public URL
3. Create a systemd unit file `cloudflared-tunnel.service` that runs the tunnel
4. Enable and start the service
5. Record the public tunnel URL — it will be needed in Sub-Task 3

**Relevant Context**
- Backend binds to `127.0.0.1:3000` (see `backend/src/config.rs` BIND_ADDR default)
- The tunnel forwards from the public HTTPS URL → `http://127.0.0.1:3000`
- The temporary free tunnel URL changes on restart — this is acceptable for the course

**Status**
[ ] pending

---

## Sub-Task 2 — Backend: expose BACKEND_URL in config and ensure BIND_ADDR is correct

**Intent**
Add `BACKEND_URL` to the `.env.example` so the developer always knows where to find
the current tunnel URL. Confirm `BIND_ADDR` stays as `127.0.0.1:3000` — the tunnel
connects to localhost, so no change is needed there.

**Expected Outcomes**
- `.env.example` has a clearly marked `BACKEND_URL` field with instructions
- No code changes to the Rust backend are required (it already works correctly)

**Todo List**
1. Add `BACKEND_URL` comment block to `backend/.env.example` explaining where to paste
   the Cloudflare tunnel URL and that it must be updated when the tunnel restarts

**Relevant Context**
- `backend/.env.example` already has all other fields
- `BIND_ADDR=127.0.0.1:3000` is correct — no change needed
- The backend `GET /health` and `POST /analyze-pdf` endpoints are already implemented

**Status**
[ ] pending

---

## Sub-Task 3 — Android: add networking permission and backend URL config

**Intent**
Add the `INTERNET` permission to the manifest (required for any HTTP call on Android)
and add a `BuildConfig` field for the backend URL so it is defined in one place and
never hardcoded in Kotlin files.

**Expected Outcomes**
- App can make outbound HTTPS calls
- `BuildConfig.BACKEND_URL` resolves to the Cloudflare tunnel URL at build time
- `BuildConfig.APP_SECRET_KEY` holds the shared secret for `X-App-Token`

**Todo List**
1. Add `<uses-permission android:name="android.permission.INTERNET"/>` to
   `AndroidManifest.xml`
2. Add `buildConfigField` entries for `BACKEND_URL` and `APP_SECRET_KEY` in
   `app/build.gradle` inside `defaultConfig`
3. Enable `buildConfig true` in the `android` block of `app/build.gradle`

**Relevant Context**
- `app/src/main/AndroidManifest.xml` — add permission before `<application>`
- `app/build.gradle` — `defaultConfig` block needs two new `buildConfigField` lines
- The `APP_SECRET_KEY` value must match what is in the VM's `/opt/jeltia/.env`

**Status**
[ ] pending

---

## Sub-Task 4 — Android: add OkHttp dependency

**Intent**
Add OkHttp to the Android project as the HTTP client for sending PDFs to the backend.
It handles multipart uploads, timeouts, and HTTPS cleanly on Android.

**Expected Outcomes**
- `implementation 'com.squareup.okhttp3:okhttp:4.12.0'` is in `app/build.gradle`
- Project syncs without errors

**Todo List**
1. Add OkHttp dependency to `app/build.gradle` dependencies block

**Relevant Context**
- `app/build.gradle` already has Material, RecyclerView, AppCompat dependencies
- No other HTTP library is currently in the project

**Status**
[ ] pending

---

## Sub-Task 5 — Android: create AnalysisResultBottomSheet

**Intent**
Create a `BottomSheetDialogFragment` that receives an `AnalysisResult` (medicines +
treatments) and displays it in a scrollable bottom sheet over the PDF Library screen.
This is purely a display component — no network calls happen here.

**Expected Outcomes**
- `AnalysisResultBottomSheet.kt` exists and can be shown from any Activity
- It displays two sections: Medicines and Treatments, each as a scrollable list
- If a section is empty it shows a "None found" message
- Layout file `bottom_sheet_analysis.xml` exists with the correct view IDs

**Todo List**
1. Create `app/src/main/res/layout/bottom_sheet_analysis.xml` with:
   - Drag handle at top
   - "Medicines" section header + RecyclerView
   - "Treatments" section header + RecyclerView
   - Empty state text for each section
2. Create `app/src/main/res/layout/analysis_item.xml` — a single row showing
   the medicine/treatment name and its details as a subtitle
3. Create `AnalysisResultBottomSheet.kt` as a `BottomSheetDialogFragment` that:
   - Accepts medicines and treatments as arguments via a companion `newInstance()`
   - Binds the two RecyclerViews using an `AnalysisItemAdapter`
4. Create `AnalysisItemAdapter.kt` — simple RecyclerView adapter for both lists

**Relevant Context**
- `app/src/main/res/layout/pdf_item.xml` — follow the same card style
- `app/src/main/java/com/jeltia/app/PdfAdapter.kt` — follow the same adapter pattern
- Material Components bottom sheet is already available via `material:1.11.0`

**Status**
[ ] pending

---

## Sub-Task 6 — Android: create AnalysisService and data models

**Intent**
Create the data models (`Medicine`, `Treatment`, `AnalysisResult`) and an
`AnalysisService` object that sends a PDF file to the backend via OkHttp and
deserializes the JSON response. This is the only place in the app that talks to
the backend.

**Expected Outcomes**
- `AnalysisResult`, `Medicine`, `Treatment` data classes exist
- `AnalysisService.analyze(file)` sends `POST /analyze-pdf` and returns
  `AnalysisResult` or throws an `AnalysisException`
- JSON deserialization uses `org.json` (already available on Android, no extra dep)

**Todo List**
1. Create `AnalysisModels.kt` with `data class Medicine`, `data class Treatment`,
   `data class AnalysisResult`
2. Create `AnalysisService.kt` as an `object` with a suspend function `analyze(file)`
   that:
   - Builds a multipart OkHttp request with the PDF file as the `pdf` field
   - Adds `X-App-Token` header from `BuildConfig.APP_SECRET_KEY`
   - POSTs to `BuildConfig.BACKEND_URL + "/analyze-pdf"`
   - Parses the JSON response into `AnalysisResult`
   - Throws `AnalysisException` on HTTP errors or parse failures

**Relevant Context**
- `backend/src/routes/analyze.rs` — the endpoint expects `multipart/form-data`,
  field name `pdf`, header `X-App-Token`
- `backend/src/watsonx/extraction.rs` — response JSON shape:
  `{ medicines: [{name, dose, frequency, duration, route}],
     treatments: [{name, area, sessions, notes}] }`

**Status**
[ ] pending

---

## Sub-Task 7 — Android: add Analyze button to PdfAdapter and wire PdfLibraryActivity

**Intent**
Add an "Analyze" button to each row in `pdf_item.xml` and `PdfAdapter`, then wire
`PdfLibraryActivity` to call `AnalysisService` when the button is tapped and show
the result in `AnalysisResultBottomSheet`. Show a loading indicator while the call
is in progress.

**Expected Outcomes**
- Each PDF row in the library has an Analyze button alongside the existing delete button
- Tapping Analyze shows a progress indicator, calls the backend, then shows the
  bottom sheet with results
- Errors (network, backend) show a Snackbar with a user-friendly message
- The analyze call runs on a background coroutine, never on the main thread

**Todo List**
1. Add a compact rounded `MaterialButton` (wrap_content width, cornerRadius 50dp,
   text "Analyze") to `pdf_item.xml` below the file name and metadata — only shown
   in the PDF Library, hidden via View.GONE on the Home screen recent list
2. Add `onAnalyze: ((File) -> Unit)?` parameter to `PdfAdapter` (nullable like
   `onDelete` — button is View.GONE when null, so Home screen rows are unaffected)
3. In `PdfLibraryActivity`:
   - Pass `onAnalyze` lambda to `PdfAdapter`
   - Launch a `lifecycleScope` coroutine on button tap
   - Disable the Analyze button while the call is in progress
   - On success: call `AnalysisResultBottomSheet.newInstance(result).show(...)`
   - On failure: show a Snackbar with a user-friendly error message
   - Re-enable the button after success or failure
4. Add `androidx.lifecycle:lifecycle-runtime-ktx` to `app/build.gradle` for
   `lifecycleScope`

**Relevant Context**
- `app/src/main/java/com/jeltia/app/PdfLibraryActivity.kt` — main wiring point
- `app/src/main/java/com/jeltia/app/PdfAdapter.kt` — add `onAnalyze` parameter
- `app/src/main/res/layout/pdf_item.xml` — add the button here
- `AnalysisService` from Sub-Task 6 provides the suspend function

**Status**
[ ] pending

---

## Notes for Implementation

- Sub-Tasks 1 and 2 are VM/backend work — done manually on the VM, not code changes
- Sub-Tasks 3–7 are Android code changes — done in Agent mode
- Sub-Tasks 3 and 4 must be completed before 5, 6, and 7
- Sub-Tasks 5 and 6 can be done in parallel
- Sub-Task 7 depends on 5 and 6 both being complete
- After Sub-Task 3, the developer must fill in `BACKEND_URL` and `APP_SECRET_KEY`
  in `app/build.gradle` with the actual tunnel URL and secret before building
