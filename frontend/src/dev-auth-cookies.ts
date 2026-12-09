const authCookies = ['child_asset_refresh', 'XSRF-TOKEN'];
export const devAuthCookieName = (name: string, port: string) => `won_${port}_${name}`;

export function backendDevCookies(header: string | undefined, port: string): string {
  const prefix = `won_${port}_`;
  return (header ?? '').split(';').map((part) => part.trim()).filter(Boolean).flatMap((part) => {
    const index = part.indexOf('=');
    if (index < 0) return [];
    const name = part.slice(0, index), value = part.slice(index + 1);
    if (name.startsWith(prefix) && authCookies.includes(name.slice(prefix.length))) return [`${name.slice(prefix.length)}=${value}`];
    if (authCookies.includes(name) || /^won_\d+_(child_asset_refresh|XSRF-TOKEN)$/.test(name)) return [];
    return [part];
  }).join('; ');
}
export function scopeDevSetCookie(header: string, port: string): string {
  const index = header.indexOf('=');
  const name = header.slice(0, index);
  return index > 0 && authCookies.includes(name) ? `${devAuthCookieName(name, port)}${header.slice(index)}` : header;
}
