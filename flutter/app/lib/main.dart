import 'package:flutter/foundation.dart';
import 'package:iziairco_core/iziairco_core.dart';
import 'package:iziairco_platform/iziairco_platform.dart';
import 'package:material_ui/material_ui.dart';

void main() {
  runApp(IziAircoApp(services: BasicPlatformServices(currentHost())));
}

/// Maps Flutter's target platform to the brand-neutral host enum.
HostPlatform currentHost() => switch (defaultTargetPlatform) {
  TargetPlatform.macOS => HostPlatform.macos,
  TargetPlatform.windows => HostPlatform.windows,
  TargetPlatform.iOS => HostPlatform.ios,
  TargetPlatform.android => HostPlatform.android,
  TargetPlatform.linux => HostPlatform.linux,
  _ => HostPlatform.other,
};

/// iziAirco house colours (same values as the Java app BLUE/NAVY).
const Color _navy = Color(0xFF152C50);
const Color _blue = Color(0xFF367DCE);

class IziAircoApp extends StatelessWidget {
  const IziAircoApp({super.key, required this.services});

  final PlatformServices services;

  @override
  Widget build(BuildContext context) {
    return MaterialApp(
      title: 'iziAirco',
      debugShowCheckedModeBanner: false,
      theme: ThemeData(
        colorScheme: ColorScheme.fromSeed(seedColor: _blue),
        scaffoldBackgroundColor: const Color(0xFFF2F6FC),
      ),
      home: OverviewScreen(services: services),
    );
  }
}

/// Minimal shared overview. Air conditioners, discovery and status follow in IZ-089–093.
class OverviewScreen extends StatelessWidget {
  const OverviewScreen({super.key, required this.services});

  final PlatformServices services;

  @override
  Widget build(BuildContext context) {
    final text = Theme.of(context).textTheme;
    return Scaffold(
      appBar: AppBar(
        backgroundColor: _blue,
        foregroundColor: Colors.white,
        title: const Text('iziAirco'),
      ),
      body: Center(
        child: Padding(
          padding: const EdgeInsets.all(24),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              const Icon(Icons.ac_unit, size: 56, color: _blue),
              const SizedBox(height: 16),
              Text(
                'No air conditioners yet',
                style: text.titleLarge?.copyWith(color: _navy),
                textAlign: TextAlign.center,
              ),
              const SizedBox(height: 8),
              Text(
                'Proof of concept: local discovery and read-only status follow in the next steps.',
                style: text.bodyMedium?.copyWith(color: _navy),
                textAlign: TextAlign.center,
              ),
              const SizedBox(height: 24),
              Text(
                '${services.host.displayName} · ${CoreBuildInfo.label}',
                key: const Key('build-label'),
                style: text.bodySmall?.copyWith(color: _navy),
              ),
            ],
          ),
        ),
      ),
    );
  }
}
