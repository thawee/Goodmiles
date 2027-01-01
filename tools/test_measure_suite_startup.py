import unittest

from measure_suite_startup import ACTIVITIES, cold_time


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
