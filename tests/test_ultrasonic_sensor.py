import unittest
from collections import deque
from types import SimpleNamespace
from unittest.mock import patch

from ultrasonic_sensor import (
    WINDOW_SIZE,
    UltrasonicReadings,
    distance_state,
    gauge,
    robust_cm,
    ultrasonic_readings,
)


class UltrasonicSensorTest(unittest.TestCase):
    def test_median_filters_outlier_and_limits_window(self) -> None:
        window: deque[float] = deque(maxlen=WINDOW_SIZE)
        self.assertEqual(robust_cm(25, window), 25)
        self.assertEqual(robust_cm(26, window), 26)
        self.assertEqual(robust_cm(400, window), 26)
        for _ in range(WINDOW_SIZE):
            corrected = robust_cm(30, window)
        self.assertEqual(corrected, 30)
        self.assertEqual(len(window), WINDOW_SIZE)

    def test_distance_state_and_gauge_boundaries(self) -> None:
        self.assertEqual(distance_state(9.9), "매우 가까움")
        self.assertEqual(distance_state(10), "가까움")
        self.assertEqual(distance_state(30), "보통")
        self.assertEqual(distance_state(100), "멀음")
        self.assertEqual(gauge(0), "." * 30)
        self.assertEqual(gauge(50), "#" * 15 + "." * 15)
        self.assertEqual(gauge(400), "#" * 30)

    def test_only_fresh_samples_are_available(self) -> None:
        readings = UltrasonicReadings()
        self.assertIsNone(readings.latest())
        readings.record(0.25)
        self.assertEqual(readings.latest()["distanceM"], 0.25)

        readings.record(None)
        self.assertIsNone(readings.latest())
        readings.record(0.5)
        self.assertEqual(readings.latest()["distanceM"], 0.5)
        with patch("ultrasonic_sensor.monotonic", return_value=float("inf")):
            self.assertIsNone(readings.latest())

    def test_gpio_measurement_path_reports_echo_and_releases_device(self) -> None:
        class FakeDistanceSensor:
            instance = None

            def __init__(self, **settings):
                FakeDistanceSensor.instance = self
                self.settings = settings
                self.normalized = None
                self.closed = False

            def __enter__(self):
                return self

            def __exit__(self, *_args):
                self.closed = True

            def _read(self):
                return self.normalized

        with patch.dict("sys.modules", {"gpiozero": SimpleNamespace(DistanceSensor=FakeDistanceSensor)}):
            with ultrasonic_readings() as readings:
                sensor = FakeDistanceSensor.instance
                self.assertEqual(sensor.settings["echo"], 21)
                self.assertEqual(sensor.settings["trigger"], 20)
                self.assertTrue(sensor.settings["partial"])
                sensor.normalized = 0.25
                self.assertEqual(sensor._read(), 0.25)
                self.assertEqual(readings.latest()["distanceM"], 1.0)
                sensor.normalized = None
                self.assertIsNone(sensor._read())
                self.assertIsNone(readings.latest())
            self.assertTrue(sensor.closed)
