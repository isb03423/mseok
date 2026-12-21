import unittest
from collections import deque
from types import SimpleNamespace
from unittest.mock import MagicMock, PropertyMock, patch

from ultrasonic_sensor import WINDOW_SIZE, distance_state, gauge, main, robust_cm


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

    def test_reads_once_per_iteration_and_releases_sensor_on_interrupt(self) -> None:
        device = MagicMock()
        sensor = device.__enter__.return_value
        distance = PropertyMock(return_value=0.25)
        type(sensor).distance = distance
        factory = MagicMock(return_value=device)

        with (
            patch.dict("sys.modules", {"gpiozero": SimpleNamespace(DistanceSensor=factory)}),
            patch("ultrasonic_sensor.sleep", side_effect=KeyboardInterrupt),
            patch("builtins.print"),
        ):
            main()

        factory.assert_called_once_with(echo=21, trigger=20, max_distance=4.0, threshold_distance=0.3, queue_len=1)
        distance.assert_called_once_with()
        device.__exit__.assert_called_once()
