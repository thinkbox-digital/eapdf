function isLocalIpv4(first: number, second: number): boolean {
  return first === 0 || first === 10 || first === 127 ||
    first === 169 && second === 254 ||
    first === 172 && second >= 16 && second <= 31 ||
    first === 192 && second === 168;
}

export function classifyLinkedTarget(url: URL): { insecureHttp: boolean; localNetwork: boolean } {
  // URL has already canonicalized IP literals, including legacy IPv4 spellings.
  const host = url.hostname.replace(/\.$/, '');
  let localNetwork: boolean;
  if (host.startsWith('[')) {
    const mapped = /^\[::ffff:([0-9a-f]+):[0-9a-f]+\]$/.exec(host);
    const first = Number.parseInt(host.slice(1), 16);
    const mappedPrefix = mapped ? Number.parseInt(mapped[1]!, 16) : 0;
    localNetwork = host === '[::]' || host === '[::1]' ||
      (first & 0xfe00) === 0xfc00 || (first & 0xffc0) === 0xfe80 ||
      !!mapped && isLocalIpv4(mappedPrefix >> 8, mappedPrefix & 255);
  } else if (/^\d+\.\d+\.\d+\.\d+$/.test(host)) {
    const [first, second] = host.split('.');
    localNetwork = isLocalIpv4(Number(first), Number(second));
  } else {
    localNetwork = !host.includes('.') || host.endsWith('.localhost') || host.endsWith('.local');
  }
  return { insecureHttp: url.protocol === 'http:', localNetwork };
}
