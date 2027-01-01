import unittest

from measure_suite_startup import ACTIVITIES, cold_time, total_pss_kib


class StartupTest(unittest.TestCase):
    activity = ACTIVITIES["drive"]
    sample = f"Status: ok\nLaunchState: COLD\nActivity: {activity}\nTotalTime: 721\nWaitTime: 830\n"

    def test_uses_drawing_time(self):
        self.assertEqual(cold_time(self.sample, self.activity), 721)

    def test_rejects_invalid_measurements(self):
        for before, after in (("COLD", "WARM"), ("COLD", ""), ("721", "-1"), ("721", "0"),
                              ("ok", "timeout"), (self.activity, ACTIVITIES["cabin"])):
            with self.subTest(after=after), self.assertRaises(ValueError):
                cold_time(self.sample.replace(before, after), self.activity)

    def test_memory_is_one_process_and_uses_pss(self):
        sample = "  TOTAL PSS: 69954    TOTAL RSS: 181428\n"
        self.assertEqual(total_pss_kib(sample), 69954)
        for invalid in ("", "TOTAL PSS: 0", "TOTAL RSS: 434", sample + sample):
            with self.subTest(invalid=invalid), self.assertRaises(ValueError):
                total_pss_kib(invalid)
