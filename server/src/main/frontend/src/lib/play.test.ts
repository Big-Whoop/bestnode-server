import { describe, expect, it } from 'vitest';
import { containerCommands, setupLink, systemOf } from './play';

describe('the Play page', () => {
  it('offers the visitor system first', () => {
    expect(systemOf('Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36')).toBe('windows');
    expect(systemOf('Mozilla/5.0 (Macintosh; Intel Mac OS X 14_5) AppleWebKit/605.1.15')).toBe('macos');
    expect(systemOf('Mozilla/5.0 (X11; Linux x86_64; rv:133.0) Gecko/20100101 Firefox/133.0')).toBe('linux');
    expect(systemOf('Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15')).toBeNull();
    expect(systemOf('Mozilla/5.0 (Linux; Android 15; Pixel 9) AppleWebKit/537.36 Mobile Safari/537.36')).toBeNull();
    expect(systemOf('')).toBeNull();
  });

  it('opens the client setup with this site filled in', () => {
    expect(setupLink('http://localhost:8357/#/setup', 'https://bestnode.example.org')).toBe(
      'http://localhost:8357/#/setup?server=https%3A%2F%2Fbestnode.example.org',
    );
  });

  it('starts the client in a container from its Compose file', () => {
    const commands = containerCommands('https://example.org/compose.yaml', 'podman').split('\n');
    expect(commands).toEqual([
      'mkdir bestnode-client && cd bestnode-client',
      'curl -LO https://example.org/compose.yaml',
      'podman compose up -d',
      'podman compose logs client | grep "web UI"',
    ]);
    expect(containerCommands('https://example.org/compose.yaml', 'docker')).toContain('docker compose up -d');
  });
});
