import 'package:iziairco_core/iziairco_core.dart';

/// Host operating systems in scope for the 0.6.0 proof of concept and later.
enum HostPlatform {
  macos('macOS'),
  windows('Windows'),
  ios('iOS'),
  android('Android'),
  linux('Linux'),
  other('Other');

  const HostPlatform(this.displayName);

  final String displayName;
}

/// What the running host offers. Every value starts as `false` and is only set
/// by an implementation that has verified it on that host: no assumed support.
final class PlatformCapabilities {
  const PlatformCapabilities({
    this.localNetworkDiscovery = false,
    this.statusAreaIcon = false,
    this.secureStorage = false,
  });

  /// Bounded mDNS/Bonjour discovery is available (IZ-093).
  final bool localNetworkDiscovery;

  /// macOS menu bar or Windows system tray icon is available.
  final bool statusAreaIcon;

  /// Platform secure storage for certificate pins and identities (IZ-091).
  final bool secureStorage;

  static const PlatformCapabilities none = PlatformCapabilities();
}

/// Entry point the app hands to the core layers.
abstract interface class PlatformServices {
  HostPlatform get host;

  PlatformCapabilities get capabilities;

  /// Shared time source, injectable for tests.
  Clock get clock;
}

/// Minimal implementation for tests and for hosts without verified services.
final class BasicPlatformServices implements PlatformServices {
  BasicPlatformServices(
    this.host, {
    Clock? clock,
    this.capabilities = PlatformCapabilities.none,
  }) : clock = clock ?? SystemClock();

  @override
  final HostPlatform host;

  @override
  final PlatformCapabilities capabilities;

  @override
  final Clock clock;
}
