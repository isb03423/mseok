import unittest
from unittest.mock import patch

from app.camera import LatestFrame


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

    @patch("app.camera.FRAME_TIMEOUT_SECONDS", 0)
    def test_stream_ends_when_no_frame_arrives(self) -> None:
        with LatestFrame() as output, self.assertRaises(StopIteration):
            next(output.frames())

    def test_final_frame_is_first_new_frame_after_request(self) -> None:
        with LatestFrame() as output:
            output.write(b"before-trigger")
            output.request_final_frame("first")
            output.write(b"final-first")
            output.write(b"later-frame")
            self.assertEqual(output.final_frame("first"), b"final-first")
            self.assertTrue(next(output.frames()).endswith(b"later-frame\r\n"))

            output.request_final_frame("second")
            output.write(b"final-second")
            self.assertEqual(output.final_frame("second"), b"final-second")
            self.assertIsNone(output.final_frame("first"))

    @patch("app.camera.monotonic", return_value=100.0)
    def test_timed_out_final_request_does_not_capture_later_vehicle(self, clock) -> None:
        with LatestFrame() as output:
            output.request_final_frame("first")
            clock.return_value = 102.0
            output.write(b"late-frame")
            self.assertIsNone(output.final_frame("first"))
