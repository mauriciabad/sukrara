#!/usr/bin/env python3
# Sukrara — https://github.com/mauriciabad/sukrara
# Copyright (C) 2026 Maurici Abad
# SPDX-License-Identifier: GPL-3.0-or-later
"""Private TestFlight guards. No account or network."""
import hashlib
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import Mock, patch

import iphone_beta as beta


class PrivateIPhone(unittest.TestCase):
    def test_upload_processor_checks(self):
        with tempfile.TemporaryDirectory() as tmp:
            package = Path(tmp)
            for marker in (b"/System/Library/Frameworks/HealthKit.framework/HealthKit", b"_OBJC_CLASS_$_HKHealthStore"):
                with self.assertRaisesRegex(SystemExit, "HealthKit"):
                    beta.check_metadata(package, marker)
            metadata = package / "Metadata.appintents/extract.actionsdata"
            metadata.parent.mkdir()
            for text in ("Undo a shortcut", "Undo a Siri shortcut"):
                action = {"descriptionMetadata": {"descriptionText": {"key": text, "table": "Siri"}}}
                metadata.write_text(json.dumps({"actions": {"UndoLastIntent": action}}))
                if "Siri" in text:
                    with self.assertRaisesRegex(SystemExit, "UndoLastIntent"):
                        beta.check_metadata(package, b"")
                else:
                    beta.check_metadata(package, b"")

    def test_build(self):
        app = dict(CFBundleIdentifier=beta.BUNDLE, CFBundleVersion="1", CFBundleShortVersionString="0.0.1",
                   SukraraLibreView="YES", SukraraHealthKit="NO", SukraraBetaBuilt="1",
                   ITSAppUsesNonExemptEncryption=False, UIBackgroundModes=["bluetooth-central"],
                   NSAlarmKitUsageDescription="alarms", NFCReaderUsageDescription="scan")
        widget = dict(app, CFBundleIdentifier=beta.BUNDLE + ".widget")
        beta.check_info(app, widget, "1")
        for bad in [dict(SukraraLibreView="NO"), dict(SukraraHealthKit="YES"), dict(CFBundleVersion="2"),
                    dict(UIBackgroundModes=[]), dict(NSAlarmKitUsageDescription="")]:
            with self.assertRaises(SystemExit):
                beta.check_info({**app, **bad}, widget, "1")

    def test_private_group(self):
        asc = Mock()
        for option in ("isInternalGroup", "publicLinkEnabled", "hasAccessToAllBuilds",
                       "iosBuildsAvailableForAppleSiliconMac", "iosBuildsAvailableForAppleVision", None):
            group = {"id": "test", "attributes": {"name": "iPhone", option: True}}
            asc.call.side_effect = [{"data": [group]}, {"data": [{"id": "unknown"}]}]
            with self.assertRaises(SystemExit):
                beta.private_group(asc, "app")

    def test_existing_build_never_claimed(self):
        with tempfile.TemporaryDirectory() as tmp, patch.object(beta, "read") as read, \
                patch.object(beta.stores, "AppStoreConnect") as api, patch.object(beta, "private_group"), \
                patch.object(beta, "submit") as submit, patch.object(beta, "altool") as altool:
            out = Path(tmp)
            (out / "export").mkdir()
            (out / "export/Sukrara.ipa").write_bytes(b"checked")
            stamp = dict(revision="sha", build="1", version="0.0.1", sha256=hashlib.sha256(b"checked").hexdigest())
            (out / "verified.json").write_text(json.dumps(stamp))
            read.side_effect = ["sha refs/heads/next", '[{"conclusion":"success"}]']
            asc = api.return_value
            asc.app_id.return_value = "app"
            asc.builds.return_value = [{"id": "not-ours"}]
            with self.assertRaisesRegex(SystemExit, "already exists"):
                beta.upload(out, "sha")
            asc.builds.assert_called_once_with("app", version="0.0.1", build="1", platform="IOS")
            submit.assert_not_called()
            altool.assert_not_called()

    def test_refuse_changed_build(self):
        with tempfile.TemporaryDirectory() as tmp:
            out = Path(tmp)
            (out / "export").mkdir()
            (out / "export/Sukrara.ipa").write_bytes(b"changed")
            (out / "verified.json").write_text(json.dumps(dict(revision="sha", sha256="before")))
            with self.assertRaisesRegex(SystemExit, "changed"):
                beta.upload(out, "sha")


if __name__ == "__main__":
    unittest.main()
