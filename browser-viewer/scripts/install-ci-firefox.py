"""Install checksum-pinned Linux Firefox/WebDriver into the given temporary directory."""
import hashlib
from pathlib import Path
import sys
import tarfile
import time
import urllib.request

root = Path(sys.argv[1]); root.mkdir(parents=True, exist_ok=True)
artifacts = [
    ('firefox.tar.xz', 'https://archive.mozilla.org/pub/firefox/releases/162.0.2/linux-x86_64/en-US/firefox-162.0.2.tar.xz', 'sha512', '838bb64bf6d99e525fcff914ee0cbfe3a27c2644299eb1af717a50a6653301abf3f92d65c7ec8ef74b9c54c32cb9d01bfdb7eac14c02bc56a6804c6ac79b39aa'),
    ('geckodriver.tar.gz', 'https://github.com/mozilla/geckodriver/releases/download/v0.37.1/geckodriver-v0.37.1-linux64.tar.gz', 'sha256', 'e815130ea95983e162ae91843b48d3a3ce991735635fce83a647afde21e09f7e'),
]
for name, url, algorithm, expected in artifacts:
    archive = root / name
    # GitHub redirects release downloads to a URL with a short-lived signature.
    if url.startswith('https://github.com/'):
        url = f'{url}?download={time.time_ns()}'
    with urllib.request.urlopen(url, timeout=120) as response, archive.open('wb') as output:
        while chunk := response.read(1024 * 1024): output.write(chunk)
    with archive.open('rb') as source:
        if hashlib.file_digest(source, algorithm).hexdigest() != expected:
            raise ValueError(f'Checksum mismatch: {name}')
    with tarfile.open(archive) as source: source.extractall(root, filter='data')
    archive.unlink()
