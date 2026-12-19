/// Identification of this proof-of-concept build. Not a store or release version.
final class CoreBuildInfo {
  const CoreBuildInfo._();

  /// Semantic development version shown in diagnostics and the UI.
  static const String version = '0.6.0-dev.1';

  /// Build channel: proof of concept only, never a production profile source.
  static const String channel = 'poc';

  /// Human-readable label, e.g. "0.6.0-dev.1 (poc)".
  static String get label => '$version ($channel)';
}
