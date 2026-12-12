"""Generate an isolated fixture directory and print its path."""
from pathlib import Path
from tempfile import mkdtemp
from zipfile import ZipFile
import wave
from base64 import b64decode

root = Path(mkdtemp(prefix="purefiles-fixtures-"))
nested = root / "Документы" / "Вложенная папка"
nested.mkdir(parents=True)
(nested / "пример.txt").write_text("PureFiles\n", encoding="utf-8")
(root / "empty.bin").touch()
(root / "sample.png").write_bytes(b64decode("iVBORw0KGgoAAAANSUhEUgAAABAAAAAQCAIAAACQkWg2AAAAI0lEQVR4nGNc9qKKgRTARJJqhlENxAEmItXBwagGYgDJoQQAaQYCKE6ym44AAAAASUVORK5CYII="))
with (root / "large.bin").open("wb") as stream:
    stream.truncate(128 * 1024 * 1024)
with wave.open(str(root / "silence.wav"), "wb") as stream:
    stream.setparams((1, 1, 8000, 0, "NONE", ""))
    stream.writeframes(bytes([128]) * 8000)
with ZipFile(root / "sample.zip", "w") as archive:
    archive.write(nested / "пример.txt", "Документы/пример.txt")
print(root)
