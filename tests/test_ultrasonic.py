import asyncio
import json
import unittest
from collections import deque
from types import SimpleNamespace
from unittest.mock import MagicMock, patch

from fastapi.responses import StreamingResponse

from app.ultrasonic import (
    WINDOW_SIZE,
    UltrasonicReadings,
    UltrasonicSample,
    distance_state,
    distance_stream,
    robust_cm,
    ultrasonic_readings,
)
from scripts.ultrasonic_monitor import gauge


def latest_sample(readings: UltrasonicReadings) -> UltrasonicSample:
    sample = readings.latest()
    assert sample is not None
    return sample


class UltrasonicSensorTest(unittest.TestCase):
    def test_sse_stream_sends_new_distances_and_missing_measurements(self) -> None:
        readings = UltrasonicReadings()

        async def check() -> None:
            request = SimpleNamespace(
                app=SimpleNamespace(state=SimpleNamespace(ultrasonic=readings)), headers={"accept": "text/event-stream"}
            )
            response = distance_stream(request)  # type: ignore[arg-type]
            assert isinstance(response, StreamingResponse)
            self.assertTrue(response.headers["content-type"].startswith("text/event-stream"))
            events = aiter(response.body_iterator)
            self.assertEqual(await anext(events), "data: null\n\n")
            readings.record(0.15)
            event = await anext(events)
            self.assertIsInstance(event, str)
            assert isinstance(event, str)
            self.assertIn('"state": "가까움"', event)
            result = json.loads(event.removeprefix("data: "))
            self.assertEqual(result["distanceM"], 0.15)
            self.assertIsInstance(result["recognitionTriggerId"], str)
            self.assertEqual(result["recognitionPhase"], "COLLECTING")
            self.assertIsNone(result["recognitionFinalAt"])
            readings.record(None)
            self.assertEqual(await anext(events), "data: null\n\n")
            readings.record(0.5)
            self.assertIn('"state": "보통"', await anext(events))
            await events.aclose()  # type: ignore[attr-defined]

        asyncio.run(check())

    def test_median_filters_outlier_and_limits_window(self) -> None:
        window: deque[float] = deque(maxlen=WINDOW_SIZE)
        self.assertEqual(robust_cm(25, window), 25)
        self.assertEqual(robust_cm(26, window), 26)
        self.assertEqual(robust_cm(400, window), 26)
        for _ in range(WINDOW_SIZE - 1):
            robust_cm(30, window)
        self.assertEqual(robust_cm(30, window), 30)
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
        self.assertEqual(latest_sample(readings)["distanceM"], 0.25)

        readings.record(None)
        self.assertIsNone(readings.latest())
        readings.record(0.5)
        self.assertEqual(latest_sample(readings)["distanceM"], 0.5)
        with patch("app.ultrasonic.monotonic", return_value=float("inf")):
            self.assertIsNone(readings.latest())

    def test_recognition_trigger_stays_stable_until_vehicle_moves_away(self) -> None:
        readings = UltrasonicReadings()
        with patch("app.ultrasonic.monotonic", return_value=100.0) as clock:
            readings.record(0.21)
            self.assertIsNone(latest_sample(readings)["recognitionTriggerId"])
            readings.record(0.20)
            first = latest_sample(readings)["recognitionTriggerId"]
            self.assertIsInstance(first, str)
            for distance in (0.15, 0.10, 0.09, 0.20, 0.21, 0.22):
                for _ in range(WINDOW_SIZE):
                    readings.record(distance)
                self.assertEqual(latest_sample(readings)["recognitionTriggerId"], first)
            for _ in range(WINDOW_SIZE):
                readings.record(0.23)
            self.assertIsNone(latest_sample(readings)["recognitionTriggerId"])
            for _ in range(WINDOW_SIZE):
                readings.record(0.10)
            second = latest_sample(readings)["recognitionTriggerId"]
            self.assertNotEqual(first, second)

            readings.record(None)
            clock.return_value = 100.5
            readings.record(0.15)
            self.assertEqual(latest_sample(readings)["recognitionTriggerId"], second)
            clock.return_value = 102.0
            readings.record(None)
            readings.record(0.15)
            self.assertNotEqual(latest_sample(readings)["recognitionTriggerId"], second)

    def test_recognition_phase_requests_only_one_final_frame_per_vehicle(self) -> None:
        request_final_frame = MagicMock()
        readings = UltrasonicReadings(request_final_frame)

        def record(cm: float) -> UltrasonicSample:
            for _ in range(WINDOW_SIZE):
                readings.record(cm / 100)
            return latest_sample(readings)

        self.assertIsNone(record(21)["recognitionPhase"])
        first = record(20)
        self.assertEqual(first["recognitionPhase"], "COLLECTING")
        trigger_id = first["recognitionTriggerId"]
        self.assertEqual(record(21)["recognitionPhase"], "PAUSED")
        self.assertEqual(record(10)["recognitionPhase"], "COLLECTING")
        request_final_frame.assert_not_called()

        final = record(9)
        self.assertEqual(final["recognitionPhase"], "FINAL")
        self.assertIsNotNone(final["recognitionFinalAt"])
        request_final_frame.assert_called_once_with(trigger_id)
        for cm in (8, 15, 21, 9):
            sample = record(cm)
            self.assertEqual(sample["recognitionPhase"], "FINAL")
            self.assertEqual(sample["recognitionTriggerId"], trigger_id)
            self.assertEqual(sample["recognitionFinalAt"], final["recognitionFinalAt"])
        request_final_frame.assert_called_once()

        readings.record(None)
        self.assertEqual(record(9)["recognitionPhase"], "FINAL")
        request_final_frame.assert_called_once()

        reset = record(23)
        self.assertIsNone(reset["recognitionPhase"])
        self.assertIsNone(reset["recognitionFinalAt"])
        # 감지 구간을 빠르게 통과해도 마지막 촬영을 요청합니다.
        second = record(8)
        self.assertEqual(second["recognitionPhase"], "FINAL")
        self.assertNotEqual(second["recognitionTriggerId"], trigger_id)
        self.assertEqual(request_final_frame.call_count, 2)
        request_final_frame.assert_called_with(second["recognitionTriggerId"])

    def test_gpio_measurement_path_reports_echo_and_releases_device(self) -> None:
        class FakeDistanceSensor:
            instance: "FakeDistanceSensor | None" = None

            def __init__(self, **settings):
                FakeDistanceSensor.instance = self
                self.settings = settings
                self.normalized: float | None = None
                self.closed = False

            def __enter__(self):
                return self

            def __exit__(self, *_args):
                self.closed = True

            def _read(self):
                return self.normalized

        gpio_factory = MagicMock()
        gpio_factory.return_value.__enter__.return_value = gpio_factory.return_value
        modules = {
            "gpiozero": SimpleNamespace(DistanceSensor=FakeDistanceSensor),
            "gpiozero.pins.lgpio": SimpleNamespace(LGPIOFactory=gpio_factory),
        }
        with patch.dict("sys.modules", modules):
            with ultrasonic_readings() as readings:
                sensor = FakeDistanceSensor.instance
                assert sensor is not None
                self.assertEqual(sensor.settings["echo"], 21)
                self.assertEqual(sensor.settings["trigger"], 20)
                self.assertIs(sensor.settings["pin_factory"], gpio_factory.return_value)
                self.assertTrue(sensor.settings["partial"])
                sensor.normalized = 0.25
                self.assertEqual(sensor._read(), 0.25)
                self.assertEqual(latest_sample(readings)["distanceM"], 1.0)
                sensor.normalized = None
                self.assertIsNone(sensor._read())
                self.assertIsNone(readings.latest())
            self.assertTrue(sensor.closed)
            gpio_factory.assert_called_once_with(chip=0)
            gpio_factory.return_value.__exit__.assert_called_once()
