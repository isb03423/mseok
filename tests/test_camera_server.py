import unittest
from unittest.mock import patch

from camera_server import LatestFrame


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
