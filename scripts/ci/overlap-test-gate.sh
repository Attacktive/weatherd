#!/usr/bin/env bash
set -euo pipefail

static_temp="${RUNNER_TEMP:-build}"
diagnostics="$static_temp/weatherd-ci"
static_log="$diagnostics/static.log"
static_status_file="$diagnostics/static.status"
monitor_pid=""

metrics() {
	python3 scripts/ci/ci_metrics.py "$@"
}

stop_monitor() {
	if [[ -n "$monitor_pid" ]]; then
		kill "$monitor_pid" 2>/dev/null || true
		wait "$monitor_pid" 2>/dev/null || true
		monitor_pid=""
	fi
}

run_static_gate() {
	# Keep the shell alive until the foreground pipeline exits or the watchdog escalates.
	trap 'exit 143' TERM
	trap 'exit 130' INT
	metrics mark static-start
	local status
	local gradle_args=(--console=plain --info --profile)
	if [[ -n "${WEATHERD_GRADLE_JVMARGS:-}" ]]; then
		gradle_args+=("-Dorg.gradle.jvmargs=${WEATHERD_GRADLE_JVMARGS}")
	fi

	if [[ -n "${WEATHERD_KOTLIN_DAEMON_JVMARGS:-}" ]]; then
		gradle_args+=("-Dkotlin.daemon.jvmargs=${WEATHERD_KOTLIN_DAEMON_JVMARGS}")
	fi

	if ./gradlew "${gradle_args[@]}" test :app:lint :app:detekt :app:assembleDebug :app:assembleDebugAndroidTest 2>&1 | tee "$static_log"; then
		status=0
	else
		status=$?
	fi

	metrics mark static-end

	printf '%s\n' "$status" > "$static_status_file.tmp"
	mv "$static_status_file.tmp" "$static_status_file"

	return "$status"
}

capture_timeout_probe() {
	local serial="$1"
	local filename="$2"
	shift 2
	local output="$diagnostics/$filename"
	if ! timeout --signal=TERM --kill-after=2s 10s adb -s "$serial" "$@" > "$output" 2>&1; then
		printf '\nADB diagnostic probe failed or exceeded 10 seconds.\n' >> "$output"
	fi

	# Failure-only diagnostics are capped, keeping the uploaded artifact bounded.
	head -c 131072 "$output" > "$output.tmp"
	mv "$output.tmp" "$output"
}

capture_instrumentation_timeout() {
	local serial="$1"
	local seconds="$2"
	printf 'Connected instrumentation exceeded its %s-second wall-time budget on %s at %s.\n' "$seconds" "$serial" "$(date -u +%FT%TZ)" | tee "$diagnostics/instrumentation-timeout.txt" >&2
	# Restrict logcat to system ANR/crash event tags; do not collect general logs, provider data, or user settings.
	capture_timeout_probe "$serial" "timeout-anr-events.log" logcat -d -b events -v threadtime -t 2000 -s am_anr:I am_crash:I am_kill:I '*:S'
	capture_timeout_probe "$serial" "timeout-activity-anr.txt" shell dumpsys activity anr
	capture_timeout_probe "$serial" "timeout-window.txt" shell dumpsys window windows
	capture_timeout_probe "$serial" "timeout-processes.txt" shell pidof com.google.android.apps.nexuslauncher xyz.attacktive.weatherd xyz.attacktive.weatherd.test
}

run_instrumentation() {
	local serial="${ANDROID_SERIAL:-emulator-5554}"
	local timeout_seconds="${WEATHERD_INSTRUMENTATION_TIMEOUT_SECONDS:-1800}"
	local status
	metrics mark instrumentation-start
	python3 scripts/ci/ci_metrics.py monitor "$serial" > "$diagnostics/monitor.log" 2>&1 &
	monitor_pid="$!"
	trap stop_monitor EXIT
	if timeout --signal=TERM --kill-after=10s "${timeout_seconds}s" env ANDROID_SERIAL="$serial" ./gradlew --console=plain --info --profile :app:connectedDebugAndroidTest 2>&1 | tee "$diagnostics/instrumentation.log"; then
		status=0
	else
		status=$?
	fi

	metrics mark instrumentation-end
	if (( status == 124 || status == 137 )); then
		capture_instrumentation_timeout "$serial" "$timeout_seconds"
	fi

	stop_monitor
	trap - EXIT
	if (( status == 0 )); then
		# Keep the existing Rome measurement gate alongside the targeted runner diagnostics.
		if [[ -f app/src/androidTest/java/xyz/attacktive/weatherd/domain/render/RomeCloudLayerIsolationTest.kt ]]; then
			local measurements
			measurements="$(adb -s "$serial" logcat -d -v brief -s RomeCloudIsolation:I | grep -F 'Rome cloud isolation' || true)"
			if [[ -z "$measurements" ]]; then
				echo "Rome cloud isolation measurements missing from emulator logcat." >&2

				return 1
			fi
			printf '%s\n' "$measurements"
			if [[ -n "${GITHUB_STEP_SUMMARY:-}" ]]; then
				{
					printf '\n### Rome cloud-layer isolation\n\n'
					printf '~~~text\n%s\n~~~\n' "$measurements"
				} >> "$GITHUB_STEP_SUMMARY"
			fi
		fi

		return
	fi

	if [[ -d app/build/outputs/androidTest-results/connected ]]; then
		find app/build/outputs/androidTest-results/connected -type f -name '*.xml' -exec cat {} +
	fi

	return "$status"
}

case "${1:-}" in
	static)
		rm -f "$static_status_file" "$static_log" "$diagnostics/static-start.json" "$diagnostics/static-end.json"
		# Ubuntu 26.04's uutils timeout escalates against the wrapper alone, leaving Gradle running.
		watchdog=timeout
		if command -v gnutimeout >/dev/null; then
			watchdog=gnutimeout
		fi

		exec "$watchdog" --signal=TERM --kill-after=5s "${WEATHERD_STATIC_TIMEOUT_SECONDS:-2100}s" bash "$0" run-static
		;;
	run-static)
		run_static_gate
		;;
	instrumentation)
		metrics mark emulator-ready
		if [[ ! -f "$static_status_file" || "$(cat "$static_status_file")" != 0 ]]; then
			echo "Run the static gate successfully before instrumentation." >&2
			exit 1
		fi

		run_instrumentation
		;;
	*)
		echo "Usage: $0 {static|instrumentation}" >&2
		exit 2
		;;
esac
