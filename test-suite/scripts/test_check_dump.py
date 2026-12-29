#!/usr/bin/env python3
"""Unit tests for test-suite/scripts/check-dump.py."""
import importlib.util
import os
import tempfile
import unittest


def _load_mod():
    p = os.path.join(os.path.dirname(os.path.abspath(__file__)), "check-dump.py")
    spec = importlib.util.spec_from_file_location("check_dump_mod", p)
    mod = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(mod)
    return mod


cd = _load_mod()


class CheckDumpTests(unittest.TestCase):
    def _write(self, xml: str) -> str:
        fd, path = tempfile.mkstemp(suffix=".xml")
        os.write(fd, xml.encode("utf-8"))
        os.close(fd)
        self.addCleanup(lambda: os.path.exists(path) and os.remove(path))
        return path

    def test_valid_portrait_passes(self):
        path = self._write(
            '<hierarchy><node package="com.ks.streamflix.dev" clickable="true" text="Settings" bounds="[32,120][300,260]"/></hierarchy>'
        )
        errs, count = cd.check_dump(path, 1080, 2400, 420, top_inset=80, bottom_inset=60)
        self.assertEqual(errs, [])
        self.assertEqual(count, 1)

    def test_upright_fails_expect_landscape(self):
        path = self._write(
            '<hierarchy><node package="com.ks.streamflix.dev" clickable="true" text="Play" bounds="[100,200][300,360]"/></hierarchy>'
        )
        errs, _ = cd.check_dump(path, 1080, 2400, 420, expect_landscape=True)
        self.assertTrue(any("NOT_LANDSCAPE" in e for e in errs))

    def test_small_target_and_clipped_fail(self):
        path = self._write(
            '<hierarchy>'
            '<node package="com.ks.streamflix.dev" clickable="true" text="Tiny" bounds="[20,100][120,140]"/>'
            '<node package="com.ks.streamflix.dev" clickable="true" text="Cut" bounds="[900,200][1150,360]"/>'
            '</hierarchy>'
        )
        errs, _ = cd.check_dump(path, 1080, 2400, 420)
        self.assertTrue(any("SMALL_TARGET" in e for e in errs))
        self.assertTrue(any("CLIPPED" in e for e in errs))

    def test_overlap_fails(self):
        path = self._write(
            '<hierarchy>'
            '<node package="com.ks.streamflix.dev" clickable="true" text="A" bounds="[100,200][400,360]"/>'
            '<node package="com.ks.streamflix.dev" clickable="true" text="B" bounds="[250,200][550,360]"/>'
            '</hierarchy>'
        )
        errs, _ = cd.check_dump(path, 1080, 2400, 420)
        self.assertTrue(any("OVERLAP" in e for e in errs))


if __name__ == "__main__":
    unittest.main()
