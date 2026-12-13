import os from 'node:os';
import Bonjour, { Service } from 'bonjour-service';
import { NetworkAdapterInfo } from '../shared/types';

export const MDNS_SERVICE_TYPE = 'focusbridge';
export const DEFAULT_WS_PORT = 8787;

const VIRTUAL_NAME_PATTERNS = [
  /vethernet/i,
  /wsl/i,
  /docker/i,
  /vmware/i,
  /virtualbox/i,
  /vbox/i,
  /hyper-v/i,
  /tailscale/i,
  /zerotier/i,
  /wireguard/i,
  /tun/i,
  /tap/i,
  /loopback/i
];

const HOTSPOT_NAME_PATTERNS = [/local area connection\*/i, /wi-fi direct/i, /hotspot/i];

export function listLanAdapters(): NetworkAdapterInfo[] {
  const ifaces = os.networkInterfaces();
  const result: NetworkAdapterInfo[] = [];

  for (const [name, entries] of Object.entries(ifaces)) {
    if (!entries) continue;
    for (const entry of entries) {
      if (entry.family !== 'IPv4' || entry.internal) continue;
      // Skip APIPA link-local 169.254.x.x
      if (entry.address.startsWith('169.254.')) continue;

      const isLikelyVirtual =
        VIRTUAL_NAME_PATTERNS.some((re) => re.test(name)) ||
        entry.address.startsWith('172.17.') ||
        entry.address.startsWith('172.18.');
      const isLikelyHotspot =
        HOTSPOT_NAME_PATTERNS.some((re) => re.test(name)) ||
        entry.address.startsWith('192.168.43.') ||
        entry.address.startsWith('192.168.137.');

      result.push({
        name,
        address: entry.address,
        netmask: entry.netmask,
        isLikelyVirtual,
        isLikelyHotspot
      });
    }
  }

  // Sort real Wi-Fi/Ethernet adapters first, virtual adapters last
  return result.sort((a, b) => {
    if (a.isLikelyVirtual !== b.isLikelyVirtual) {
      return a.isLikelyVirtual ? 1 : -1;
    }
    if (a.address.startsWith('192.168.') && !b.address.startsWith('192.168.')) return -1;
    if (!a.address.startsWith('192.168.') && b.address.startsWith('192.168.')) return 1;
    return a.name.localeCompare(b.name);
  });
}

export function pickPreferredLanIp(adapters: NetworkAdapterInfo[], configuredIp: string | null): string {
  if (configuredIp && adapters.some((a) => a.address === configuredIp)) {
    return configuredIp;
  }
  return adapters[0]?.address ?? '127.0.0.1';
}

export class MdnsBroadcaster {
  private bonjour: Bonjour | null = null;
  private publishedService: Service | null = null;

  start(params: { port: number; pcDeviceId: string; pcName: string }): void {
    this.stop();
    try {
      this.bonjour = new Bonjour();
      this.publishedService = this.bonjour.publish({
        name: `StudyBuddy-${params.pcName}`,
        type: MDNS_SERVICE_TYPE,
        protocol: 'tcp',
        port: params.port,
        txt: {
          v: '1',
          port: String(params.port),
          deviceId: params.pcDeviceId,
          name: params.pcName
        }
      });
    } catch {
      // mDNS may fail on restricted interfaces; manual/last-known IP fallback remains available
    }
  }

  stop(): void {
    try {
      this.publishedService?.stop?.();
      this.bonjour?.unpublishAll?.();
      this.bonjour?.destroy?.();
    } catch {
      // Ignore cleanup errors
    } finally {
      this.publishedService = null;
      this.bonjour = null;
    }
  }
}

export function getWindowsFirewallCommand(port: number): string {
  return `New-NetFirewallRule -DisplayName "StudyBuddy WebSocket (TCP ${port})" -Direction Inbound -Protocol TCP -LocalPort ${port} -Action Allow -Profile Any`;
}
