import 'package:iziairco_core/iziairco_core.dart';
import 'package:iziairco_platform/iziairco_platform.dart';
import 'package:test/test.dart';

void main() {
  test('capabilities default to unsupported', () {
    const caps = PlatformCapabilities.none;
    expect(caps.localNetworkDiscovery, isFalse);
    expect(caps.statusAreaIcon, isFalse);
    expect(caps.secureStorage, isFalse);
  });

  test('basic services expose host, capabilities and an injectable clock', () {
    final clock = ManualClock(DateTime.utc(2026, 12, 19));
    final services = BasicPlatformServices(HostPlatform.macos, clock: clock);
    expect(services.host.displayName, 'macOS');
    expect(services.capabilities.statusAreaIcon, isFalse);
    expect(identical(services.clock, clock), isTrue);
  });

  test('every host has a display name', () {
    for (final host in HostPlatform.values) {
      expect(host.displayName, isNotEmpty);
    }
  });
}
