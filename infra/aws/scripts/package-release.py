"""Create a reproducible allowlisted deployment archive from Git objects only."""
import argparse
import gzip
import io
import tarfile
from pathlib import Path
from release_lib import FILES, PREFIX, archive_files, checksum, git, sha


def package(commit):
    sha(commit)
    buffer = io.BytesIO()
    with tarfile.open(fileobj=buffer, mode="w", format=tarfile.USTAR_FORMAT) as archive:
        for name in sorted(FILES):
            path = PREFIX + name
            entry = git("ls-tree", commit, "--", path).split()
            if len(entry) < 3 or entry[0] not in (b"100644", b"100755"):
                raise ValueError(f"Missing or linked deployment file: {name}")
            data = git("cat-file", "blob", entry[2].decode())
            info = tarfile.TarInfo(path)
            info.size = len(data)
            info.mode = 0o750 if name.endswith(".sh") else 0o644
            archive.addfile(info, io.BytesIO(data))
    output = io.BytesIO()
    # GzipFile also fixes the OS header across Python/OS versions.
    with gzip.GzipFile(filename="", mode="wb", fileobj=output, mtime=0) as compressed:
        compressed.write(buffer.getvalue())
    data = output.getvalue()
    archive_files(data)
    return data


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--commit", required=True)
    parser.add_argument("--output", required=True)
    args = parser.parse_args()
    data = package(args.commit)
    Path(args.output).write_bytes(data)
    Path(args.output + ".sha256").write_text(checksum(data) + "  deployment.tar.gz\n", encoding="ascii")
