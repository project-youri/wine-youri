"""Publishes the results of smoke.sh as annotations, which can be read through the API."""
import base64
import io
import re
import sys

from PIL import Image

part = sys.argv[1]
log = open("smoke/logcat.txt", errors="replace").read().splitlines()
wanted = re.compile(r"FATAL|AndroidRuntime|^F/|DEBUG +\(|libc +\(.*Fatal|RustStdoutStderr|linker|youriui|[Ss]lint|"
                    r"ANativeActivity|NativeActivity|Unable to|UnsatisfiedLink|has died|Force finishing|ActivityManager.*youri")


def publish(title, text):
    chunks = [text[i:i + 3500] for i in range(0, len(text), 3500)][:9]
    for i, chunk in enumerate(chunks):
        print(f"::notice title={title}{i}::" + chunk.replace("%", "%25").replace("\r", "").replace("\n", "%0A"))


if part == "state":
    publish("state", open("smoke/state.txt", errors="replace").read())
elif part == "log":
    publish("log", "\n".join(line[:220] for line in log if wanted.search(line)))
else:
    image = Image.open(f"smoke/{part}.png").convert("RGB")
    image.thumbnail((480, 480))
    out = io.BytesIO()
    image.save(out, "JPEG", quality=45)
    publish(part, base64.b64encode(out.getvalue()).decode())
