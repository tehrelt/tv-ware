"""Inspect and optimize an Android TV, retaining its original settings for rollback."""

import json
import os
import re
import shlex
import tempfile
from collections.abc import Callable
from dataclasses import dataclass, field
from hashlib import sha256
from pathlib import Path

from .adb_client import AdbClient, AdbError
from .presets import (
    AIRPLAY_TV_PACKAGE,
    ANIMATION_KEYS,
    HAPP_PACKAGES,
    LAUNCHER_ACTIVITY,
    LAUNCHER_DREAM_COMPONENT,
    LAUNCHER_PACKAGE,
    SCREENSAVER_KEYS,
    STOCK_LAUNCHER_PACKAGES,
)

_BOOT_ID = r"[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}"
_PACKAGE = r"[A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z][A-Za-z0-9_]*)*"
_COMPONENT = rf"{_PACKAGE}/\.?[A-Za-z_$][A-Za-z0-9_.$]*"
_SCALE = r"(?:[0-9]+(?:\.[0-9]*)?|\.[0-9]+)(?:[eE][+-]?[0-9]+)?|null"
_SCREENSAVER_BOOL = r"[01]|null"
_SCREENSAVER_COMPONENTS = rf"null|{_COMPONENT}(?:,{_COMPONENT})*"
_REJECTION = re.compile(
    r"^\s*(?:(?:java\.lang\.)?SecurityException\b|Failure\b|Unknown package:|DELETE_FAILED_|INSTALL_FAILED_)",
    re.IGNORECASE | re.MULTILINE,
)
_FAILURE = re.compile(
    r"^\s*(?:Exception\b|Error(?:\s*:|\s*$)|java\.lang\.\w*Exception\b)",
    re.IGNORECASE | re.MULTILINE,
)
_TRANSPORT_FAILURE = re.compile(
    r"^\s*(?:adb:\s*error:|error:\s*(?:device\b|no devices\b|more than one\b|"
    r"closed\b|protocol fault\b|transport\b|connection\b))",
    re.IGNORECASE | re.MULTILINE,
)
_PROTECTED = {LAUNCHER_PACKAGE, "com.android.settings"}
_SET_HOME = "cmd package set-home-activity --user current"
_WHITELIST = "dumpsys deviceidle whitelist"


@dataclass(frozen=True)
class DeviceInspection:
    device_id: str
    model: str
    android_version: str
    sdk: int
    home_component: str | None
    animation_scales: dict[str, str]
    happ_whitelisted: bool
    installed_packages: set[str]
    disabled_packages: set[str]
    screensaver_settings: dict[str, str] = field(default_factory=dict)
    airplay_whitelisted: bool = False


@dataclass(frozen=True)
class ApplyPlan:
    enable_fast_animations: bool
    whitelist_happ: bool
    set_home_launcher: bool
    disable_stock_launcher: bool
    packages_to_disable: list[str]
    set_idle_screensaver: bool = False
    animation_scale: str = "0.25"
    whitelist_airplay: bool = False


@dataclass(frozen=True)
class ApplyReport:
    actions: list[str]
    errors: list[str]


def _read(adb: AdbClient, serial: str, command: str) -> str:
    result = adb.shell(serial, command)
    if result.returncode:
        raise AdbError(
            f"{command}: {result.stderr.strip() or result.stdout.strip() or result.returncode}"
        )
    return result.stdout.strip()


def _safe_id(value: str) -> str:
    return re.sub(r"[^A-Za-z0-9_.-]|\.{2,}", "_", value).strip(".") or "device"


def _device_id(adb: AdbClient, serial: str) -> str:
    value = _read(adb, serial, "getprop ro.serialno")
    return serial if value.lower() in {"", "unknown"} else value


def snapshot_path(state_dir: Path, device_id: str) -> Path:
    digest = sha256(device_id.encode("utf-8")).hexdigest()[:16]
    return state_dir / f"{_safe_id(device_id)[:100]}-{digest}.json"


def _packages(text: str) -> set[str]:
    return {
        match[1]
        for line in text.splitlines()
        if (match := re.fullmatch(rf"package:({_PACKAGE})", line.strip()))
    }


def inspect_device(adb: AdbClient, serial: str) -> DeviceInspection:
    model = _read(adb, serial, "getprop ro.product.model")
    version = _read(adb, serial, "getprop ro.build.version.release")
    sdk = _read(adb, serial, "getprop ro.build.version.sdk")
    device_id = _device_id(adb, serial)
    home = _read(
        adb,
        serial,
        "cmd package resolve-activity --brief --user current "
        "-a android.intent.action.MAIN -c android.intent.category.HOME",
    )
    component = next(
        (
            line.strip()
            for line in reversed(home.splitlines())
            if re.fullmatch(_COMPONENT, line.strip())
        ),
        None,
    )
    scales = {
        key: _read(adb, serial, f"settings get global {key}") or "null"
        for key in ANIMATION_KEYS
    }
    screensaver = {
        key: _read(adb, serial, f"settings get secure {key}") or "null"
        for key in SCREENSAVER_KEYS
    }
    whitelist = re.split(r"[,\s]+", _read(adb, serial, _WHITELIST))
    disabled = _packages(_read(adb, serial, "pm list packages -d"))
    installed = _packages(_read(adb, serial, "pm list packages"))
    return DeviceInspection(
        device_id,
        model,
        version,
        int(sdk) if sdk.isascii() and sdk.isdecimal() else 0,
        component,
        scales,
        any(pkg in whitelist for pkg in HAPP_PACKAGES),
        installed,
        disabled,
        screensaver,
        AIRPLAY_TV_PACKAGE in whitelist,
    )


def _matches(pattern: str, value: object) -> bool:
    return isinstance(value, str) and re.fullmatch(pattern, value) is not None


def _valid_screensaver_entry(key: str, value: object) -> bool:
    if key == "screensaver_components":
        return _matches(_SCREENSAVER_COMPONENTS, value)
    return key in SCREENSAVER_KEYS and _matches(_SCREENSAVER_BOOL, value)


def _validate_snapshot(snapshot: dict, device_id: str) -> dict:
    if (
        not isinstance(snapshot, dict)
        or not {"home_component", "animation_scales", "disabled_packages"}
        <= snapshot.keys()
    ):
        raise ValueError("invalid snapshot structure")
    if snapshot.get("device_id") != device_id:
        raise ValueError("snapshot device identity does not match")
    if not isinstance(snapshot.get("home_switched", False), bool):
        raise ValueError("invalid snapshot HOME switch record")
    pending = snapshot.get("pending_package")
    if "pending_package" in snapshot and (
        not isinstance(pending, dict)
        or pending.keys() != {"package", "method"}
        or not _matches(_PACKAGE, pending.get("package"))
        or pending.get("method") not in ("disable", "uninstall")
    ):
        raise ValueError("invalid pending package record")
    if "recovery_boot_id" in snapshot and (
        not pending or not _matches(_BOOT_ID, snapshot["recovery_boot_id"])
    ):
        raise ValueError("invalid package recovery boot ID")
    home, scales, packages = (
        snapshot[key]
        for key in ("home_component", "animation_scales", "disabled_packages")
    )
    if home is not None and not _matches(_COMPONENT, home):
        raise ValueError("invalid snapshot HOME")
    if not isinstance(scales, dict) or any(
        key not in ANIMATION_KEYS or not _matches(_SCALE, value)
        for key, value in scales.items()
    ):
        raise ValueError("invalid snapshot animation scales")
    if not isinstance(packages, dict) or any(
        not _matches(_PACKAGE, pkg) or method not in ("disable", "uninstall")
        for pkg, method in packages.items()
    ):
        raise ValueError("invalid snapshot package record")
    screensaver = snapshot.get("screensaver_settings")
    if "screensaver_settings" in snapshot and (
        not isinstance(screensaver, dict)
        or any(
            not _valid_screensaver_entry(key, value)
            for key, value in screensaver.items()
        )
    ):
        raise ValueError("invalid snapshot screensaver settings")
    return snapshot


def _load_snapshot(path: Path, device_id: str) -> dict:
    legacy = path.with_name(f"{_safe_id(device_id)}.json")
    if legacy != path:
        try:
            legacy.lstat()
        except FileNotFoundError:
            pass
        else:
            raise ValueError(f"Cannot verify identity of legacy snapshot: {legacy}")
    return _validate_snapshot(json.loads(path.read_text(encoding="utf-8")), device_id)


def _save_snapshot(path: Path, snapshot: dict) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    temp = tempfile.NamedTemporaryFile(
        mode="w", encoding="utf-8", dir=path.parent, delete=False
    )
    temp_path = Path(temp.name)
    try:
        with temp:
            json.dump(snapshot, temp, indent=2)
            temp.flush()
            os.fsync(temp.fileno())
        temp_path.replace(path)
    finally:
        temp_path.unlink(missing_ok=True)


class _CommandRejected(AdbError):
    """The remote command explicitly reported a rejection."""


def _command(adb: AdbClient, serial: str, command: str) -> str:
    result = adb.shell(serial, command)
    output = f"{result.stdout}\n{result.stderr}".strip()
    if _TRANSPORT_FAILURE.search(result.stderr):
        raise AdbError(f"{command}: {output}")
    if _REJECTION.search(output):
        raise _CommandRejected(f"{command}: {output}")
    if result.returncode or _FAILURE.search(output):
        raise AdbError(f"{command}: {output or result.returncode}")
    return result.stdout.strip()


def _restore_package(package: str, method: str) -> str:
    return (
        f"pm enable {package}"
        if method == "disable"
        else f"cmd package install-existing {package}"
    )


def apply_optimizations(
    adb: AdbClient,
    serial: str,
    inspection: DeviceInspection,
    plan: ApplyPlan,
    state_dir: Path,
    log_cb: Callable[[str], None] | None = None,
) -> ApplyReport:
    report = ApplyReport([], [])
    device_id = inspection.device_id
    path = snapshot_path(state_dir, device_id)
    try:
        try:
            snapshot = _load_snapshot(path, device_id)
            if (
                plan.set_idle_screensaver
                and "screensaver_settings" not in snapshot
                and inspection.screensaver_settings
            ):
                snapshot = _validate_snapshot(
                    {
                        **snapshot,
                        "screensaver_settings": inspection.screensaver_settings,
                    },
                    device_id,
                )
                _save_snapshot(path, snapshot)
        except FileNotFoundError:
            raw_snapshot = dict(
                device_id=device_id,
                home_component=inspection.home_component,
                animation_scales=inspection.animation_scales,
                disabled_packages={},
            )
            if inspection.screensaver_settings:
                raw_snapshot["screensaver_settings"] = inspection.screensaver_settings
            snapshot = _validate_snapshot(raw_snapshot, device_id)
            _save_snapshot(path, snapshot)
        if "pending_package" in snapshot:
            raise ValueError(
                "Pending package mutation; run rollback before applying changes"
            )
    except (AdbError, OSError, ValueError) as exc:
        _record(report.errors, f"Snapshot {path}: {exc}", log_cb)
        return report

    def run(command: str) -> bool:
        return _run(adb, serial, command, report, log_cb)

    def disable(package: str) -> None:
        nonlocal snapshot
        if (
            package in _PROTECTED
            or package in inspection.disabled_packages
            or "pending_package" in snapshot
        ):
            return
        snapshot = _disable_package(
            adb, serial, package, path, snapshot, report, log_cb
        )

    if plan.enable_fast_animations:
        if not _matches(_SCALE, plan.animation_scale) or plan.animation_scale == "null":
            _record(
                report.errors,
                f"Invalid animation scale: {plan.animation_scale!r}",
                log_cb,
            )
        else:
            for key in ANIMATION_KEYS:
                run(f"settings put global {key} {plan.animation_scale}")
    if plan.whitelist_happ:
        happ = [pkg for pkg in HAPP_PACKAGES if pkg in inspection.installed_packages]
        for pkg in happ:
            run(f"{_WHITELIST} +{pkg}")
        if not happ:
            _record(
                report.actions, "Skipped Happ whitelist: Happ is not installed", log_cb
            )
    if plan.whitelist_airplay:
        if AIRPLAY_TV_PACKAGE in inspection.installed_packages:
            run(f"{_WHITELIST} +{AIRPLAY_TV_PACKAGE}")
            run(f"appops set {AIRPLAY_TV_PACKAGE} SYSTEM_ALERT_WINDOW allow")
        else:
            _record(
                report.actions,
                "Skipped AirPlay TV setup: AirPlay TV is not installed",
                log_cb,
            )

    previous_home = _home_package(inspection.home_component)
    if plan.set_home_launcher or plan.disable_stock_launcher:
        _apply_launcher(snapshot, inspection, plan, run, disable, report, log_cb)
    if plan.set_idle_screensaver:
        if LAUNCHER_PACKAGE not in inspection.installed_packages:
            _record(
                report.errors,
                f"Cannot set idle screensaver: {LAUNCHER_PACKAGE} is not installed",
                log_cb,
            )
        else:
            run("settings put secure screensaver_enabled 1")
            run(
                f"settings put secure screensaver_components {LAUNCHER_DREAM_COMPONENT}"
            )
            run("settings put secure screensaver_activate_on_sleep 1")
            run("settings put secure screensaver_activate_on_dock 1")
    for pkg in plan.packages_to_disable:
        if not _matches(_PACKAGE, pkg):
            _record(report.errors, f"Invalid package name: {pkg!r}", log_cb)
        elif (
            pkg not in STOCK_LAUNCHER_PACKAGES
            and pkg != previous_home
            and pkg in inspection.installed_packages
        ):
            disable(pkg)
    return report


def _home_package(component: str | None) -> str:
    return (component or "").partition("/")[0]


def _is_restorable_home(component: str | None) -> bool:
    if component is None:
        return False
    package, _, activity = component.partition("/")
    return package != "android" and activity.rsplit(".", 1)[-1] != "ResolverActivity"


def _stock_package(snapshot: dict, inspection: DeviceInspection) -> str | None:
    original = _home_package(snapshot["home_component"])
    candidates = inspection.installed_packages.intersection(STOCK_LAUNCHER_PACKAGES)
    if original in candidates:
        return original
    return next(
        (
            pkg
            for pkg in STOCK_LAUNCHER_PACKAGES
            if pkg in candidates and pkg not in inspection.disabled_packages
        ),
        None,
    )


def _apply_launcher(
    snapshot: dict,
    inspection: DeviceInspection,
    plan: ApplyPlan,
    run: Callable[[str], bool],
    disable: Callable[[str], None],
    report: ApplyReport,
    log_cb: Callable[[str], None] | None,
) -> None:
    if not _is_restorable_home(snapshot["home_component"]):
        _record(
            report.errors,
            "Cannot change launchers: original HOME is unrestorable",
            log_cb,
        )
        return
    if LAUNCHER_PACKAGE not in inspection.installed_packages:
        _record(
            report.errors,
            f"Cannot change launchers: {LAUNCHER_PACKAGE} is not installed",
            log_cb,
        )
        return
    switched = plan.set_home_launcher and run(f"{_SET_HOME} {LAUNCHER_ACTIVITY}")
    if plan.disable_stock_launcher:
        if switched or _home_package(inspection.home_component) == LAUNCHER_PACKAGE:
            if stock := _stock_package(snapshot, inspection):
                disable(stock)
        elif not plan.set_home_launcher:
            _record(
                report.errors,
                f"Cannot disable stock HOME before {LAUNCHER_PACKAGE} is active",
                log_cb,
            )
    if switched:
        run("input keyevent KEYCODE_HOME")


def _record(
    messages: list[str], message: str, log_cb: Callable[[str], None] | None
) -> None:
    messages.append(message)
    if log_cb is not None:
        log_cb(message)


def _run(
    adb: AdbClient,
    serial: str,
    command: str,
    report: ApplyReport,
    log_cb: Callable[[str], None] | None,
) -> bool:
    try:
        _command(adb, serial, command)
    except AdbError as exc:
        _record(report.errors, str(exc), log_cb)
        return False
    _record(report.actions, command, log_cb)
    return True


def _package_changed(adb: AdbClient, serial: str, package: str, method: str) -> bool:
    command = "pm list packages -d" if method == "disable" else "pm list packages"
    text = _command(adb, serial, command)
    if any(
        not re.fullmatch(rf"package:{_PACKAGE}", line.strip())
        for line in text.splitlines()
        if line.strip()
    ):
        raise AdbError(f"{command}: invalid package inventory: {text}")
    present = package in _packages(text)
    return present if method == "disable" else not present


def _finish_package(path: Path, snapshot: dict, changed: bool) -> dict:
    updated = snapshot.copy()
    updated.pop("recovery_boot_id", None)
    pending = updated.pop("pending_package")
    if changed:
        updated["disabled_packages"] = {
            **snapshot["disabled_packages"],
            pending["package"]: pending["method"],
        }
    _save_snapshot(path, updated)
    return updated


def _disable_package(
    adb: AdbClient,
    serial: str,
    pkg: str,
    path: Path,
    snapshot: dict,
    report: ApplyReport,
    log_cb: Callable[[str], None] | None,
) -> dict:
    errors = []
    for method, command in (
        ("disable", f"pm disable-user --user 0 {pkg}"),
        ("uninstall", f"pm uninstall -k --user 0 {pkg}"),
    ):
        pending = {**snapshot, "pending_package": {"package": pkg, "method": method}}
        try:
            _save_snapshot(path, pending)
            snapshot = pending
            try:
                _command(adb, serial, command)
                changed = True
            except AdbError as exc:
                changed = _package_changed(adb, serial, pkg, method)
                if not changed:
                    if not isinstance(exc, _CommandRejected):
                        raise AdbError(
                            f"{exc}; package may still change, rollback required"
                        ) from exc
                    errors.append(str(exc))
            snapshot = _finish_package(path, snapshot, changed)
        except (AdbError, OSError) as exc:
            _record(report.errors, f"Cannot complete {method} for {pkg}: {exc}", log_cb)
            return snapshot
        if changed:
            _record(report.actions, command, log_cb)
            return snapshot
    _record(report.errors, "; fallback failed: ".join(errors), log_cb)
    return snapshot


def _recover_pending(
    adb: AdbClient,
    serial: str,
    path: Path,
    snapshot: dict,
    report: ApplyReport,
    log_cb: Callable[[str], None] | None,
) -> dict:
    pending = snapshot["pending_package"]
    pkg, method = pending["package"], pending["method"]
    # A new boot fences commands from the interrupted ADB session; inventory cannot.
    try:
        boot = _read(adb, serial, "cat /proc/sys/kernel/random/boot_id")
        if not _matches(_BOOT_ID, boot):
            raise AdbError("cannot identify current device boot")
        if "recovery_boot_id" not in snapshot:
            updated = {**snapshot, "recovery_boot_id": boot}
            _save_snapshot(path, updated)
            snapshot = updated
    except (AdbError, OSError) as exc:
        _record(report.errors, f"Cannot establish package recovery boot: {exc}", log_cb)
        boot = None
    if method == "uninstall" and not _run(
        adb, serial, _restore_package(pkg, method), report, log_cb
    ):
        return snapshot
    if not _run(adb, serial, _restore_package(pkg, "disable"), report, log_cb):
        return snapshot
    try:
        missing = _package_changed(adb, serial, pkg, "uninstall")
        disabled = _package_changed(adb, serial, pkg, "disable")
        if missing or disabled:
            raise AdbError(f"{pkg} is still missing or disabled")
        if boot is None:
            return snapshot
        if boot == snapshot["recovery_boot_id"]:
            raise AdbError(f"{pkg} may still change; reboot the TV and retry rollback")
        return _finish_package(path, snapshot, True)
    except (AdbError, OSError) as exc:
        _record(report.errors, f"Cannot verify or record recovery: {exc}", log_cb)
        return snapshot


def rollback_device(
    adb: AdbClient,
    serial: str,
    state_dir: Path,
    log_cb: Callable[[str], None] | None = None,
) -> ApplyReport:
    report = ApplyReport([], [])
    try:
        device_id = _device_id(adb, serial)
        path = snapshot_path(state_dir, device_id)
        snapshot = _load_snapshot(path, device_id)
    except (AdbError, OSError, ValueError) as exc:
        _record(report.errors, f"Cannot load rollback snapshot: {exc}", log_cb)
        return report

    pending = snapshot.get("pending_package", {})
    if pending:
        snapshot = _recover_pending(adb, serial, path, snapshot, report, log_cb)
    for pkg, method in snapshot["disabled_packages"].items():
        if pkg != pending.get("package"):
            _run(adb, serial, _restore_package(pkg, method), report, log_cb)
    home = snapshot["home_component"]
    if home is not None and _is_restorable_home(home):
        _run(adb, serial, f"{_SET_HOME} {shlex.quote(home)}", report, log_cb)
    elif home is not None or snapshot.get("home_switched"):
        _record(
            report.errors,
            "Cannot roll back launcher: original HOME is unrestorable",
            log_cb,
        )
    for key, value in snapshot["animation_scales"].items():
        command = (
            f"settings delete global {key}"
            if value == "null"
            else f"settings put global {key} {value}"
        )
        _run(adb, serial, command, report, log_cb)
    for key, value in snapshot.get("screensaver_settings", {}).items():
        command = (
            f"settings delete secure {key}"
            if value == "null"
            else f"settings put secure {key} {shlex.quote(value)}"
        )
        _run(adb, serial, command, report, log_cb)
    return report
