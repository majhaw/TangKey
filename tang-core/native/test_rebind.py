# SPDX-License-Identifier: GPL-3.0-only
"""Host Linux kernel socket-option experiment, not Android JNI qualification."""
import errno
import socket
import unittest


class ExactEndpointRebindTest(unittest.TestCase):
    def exercise(self, reuse):
        def new():
            s = socket.socket()
            try:
                s.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, int(reuse))
                s.setsockopt(socket.SOL_SOCKET, socket.SO_BINDTODEVICE, b"lo\0")
                return s
            except BaseException:
                s.close()
                raise

        with new() as server:
            server.bind(("127.0.0.1", 0))
            endpoint = server.getsockname()
            server.listen()
            with new() as rival:
                with self.assertRaises(OSError) as error:
                    rival.bind(endpoint)
                self.assertEqual(errno.EADDRINUSE, error.exception.errno)
            with socket.create_connection(endpoint, timeout=2) as client:
                with server.accept()[0] as child:
                    child.settimeout(2)
                    child.shutdown(socket.SHUT_WR)
                    self.assertEqual(b"", client.recv(1))
                    client.shutdown(socket.SHUT_WR)
                    self.assertEqual(b"", child.recv(1))
        with new() as rebound:
            if reuse:
                rebound.bind(endpoint)
                rebound.listen()
                self.assertEqual(endpoint, rebound.getsockname())
            else:
                with self.assertRaises(OSError) as error:
                    rebound.bind(endpoint)
                self.assertEqual(errno.EADDRINUSE, error.exception.errno)

    def test_no_reuse_active_listener_and_time_wait_denied(self):
        self.exercise(False)

    def test_reuse_active_listener_denied_but_closed_endpoint_rebinds(self):
        self.exercise(True)


if __name__ == "__main__":
    unittest.main()
