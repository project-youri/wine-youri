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
    publish("log", "\n".join(line[:700] for line in log if wanted.search(line)))
else:
    # one or more screenshots side by side, small enough for the annotations of one step
    names = sys.argv[2:] or [part]
    images = [Image.open(f"smoke/{name}.png").convert("RGB") for name in names]
    for image in images:
        image.thumbnail((480, 480))
    sheet = Image.new("RGB", (sum(i.width for i in images) + 4 * (len(images) - 1), max(i.height for i in images)), "red")
    x = 0
    for image in images:
        sheet.paste(image, (x, 0))
        x += image.width + 4
    for quality in (60, 45, 35, 25, 15):
        out = io.BytesIO()
        sheet.save(out, "JPEG", quality=quality)
        text = base64.b64encode(out.getvalue()).decode()
        if len(text) <= 31500:
            break
    publish(part, text)
