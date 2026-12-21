import unittest
from contextlib import contextmanager
from types import SimpleNamespace
from unittest.mock import MagicMock, patch

from fastapi import HTTPException, Request

from camera_server import LatestFrame, app, distance, home, lifespan, video
from ultrasonic_sensor import UltrasonicReadings


class LatestFrameTest(unittest.TestCase):
    def test_clients_receive_latest_shared_frame(self) -> None:
        with LatestFrame() as output:
            first = output.frames()
            second = output.frames()
            self.assertEqual(output.write(b"jpeg"), 4)
            expected = b"--frame\r\nContent-Type: image/jpeg\r\nContent-Length: 4\r\n\r\njpeg\r\n"
            self.assertEqual(next(first), expected)
            self.assertEqual(next(second), expected)

            output.write(b"skipped")
            output.write(b"latest")
            self.assertTrue(next(first).endswith(b"latest\r\n"))
            self.assertTrue(next(second).endswith(b"latest\r\n"))

            output.stop()
            with self.assertRaises(StopIteration):
                next(first)
            with self.assertRaises(StopIteration):
                next(second)

    @patch("camera_server.FRAME_TIMEOUT_SECONDS", 0)
    def test_stream_ends_when_no_frame_arrives(self) -> None:
        with LatestFrame() as output, self.assertRaises(StopIteration):
            next(output.frames())


class EdgeDeviceTest(unittest.IsolatedAsyncioTestCase):
    async def test_both_routes_share_one_server_and_release_hardware(self) -> None:
        camera = MagicMock()
        camera.sensor_modes = [{"fps": 62.5, "size": (640, 480), "bit_depth": 10}]
        camera_modules = {
            "libcamera": SimpleNamespace(ColorSpace=MagicMock()),
            "picamera2": SimpleNamespace(Picamera2=MagicMock(return_value=camera)),
            "picamera2.encoders": SimpleNamespace(MJPEGEncoder=MagicMock()),
            "picamera2.outputs": SimpleNamespace(FileOutput=MagicMock()),
        }
        readings = UltrasonicReadings()
        sensor_closed = False

        @contextmanager
        def sensor_context():
            nonlocal sensor_closed
            try:
                yield readings
            finally:
                sensor_closed = True

        with (
            patch.dict("sys.modules", camera_modules),
            patch("camera_server.ultrasonic_readings", sensor_context),
        ):
            async with lifespan(app):
                request = Request({"type": "http", "app": app})
                self.assertIn("/video", home())
                self.assertIn("/distance", home())
                self.assertEqual(video(request).media_type, "multipart/x-mixed-replace; boundary=frame")
                self.assertTrue({"/video", "/distance"}.issubset(app.openapi()["paths"]))
                with self.assertRaises(HTTPException) as error:
                    distance(request)
                self.assertEqual(error.exception.status_code, 503)
                readings.record(0.25)
                self.assertEqual(distance(request)["distanceM"], 0.25)
                self.assertFalse(sensor_closed)

        self.assertTrue(sensor_closed)
        camera.start_recording.assert_called_once()
        camera.stop_recording.assert_called_once()
        camera.close.assert_called_once()
