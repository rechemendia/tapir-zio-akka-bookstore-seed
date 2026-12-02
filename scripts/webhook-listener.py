import http.server
import sys

port = int(sys.argv[1]) if len(sys.argv) > 1 else 9100


class Handler(http.server.BaseHTTPRequestHandler):
    def do_POST(self):
        length = int(self.headers.get("Content-Length", 0))
        print("WEBHOOK", self.rfile.read(length).decode(), flush=True)
        self.send_response(200)
        self.end_headers()

    def log_message(self, *args):
        pass


http.server.HTTPServer(("127.0.0.1", port), Handler).serve_forever()
