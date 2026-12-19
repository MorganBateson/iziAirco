import 'package:flutter_test/flutter_test.dart';
import 'package:iziairco_app/main.dart';
import 'package:iziairco_core/iziairco_core.dart';
import 'package:iziairco_platform/iziairco_platform.dart';

void main() {
  testWidgets('overview shows the empty state and build label', (tester) async {
    final services = BasicPlatformServices(
      HostPlatform.macos,
      clock: ManualClock(DateTime.utc(2026, 12, 19)),
    );
    await tester.pumpWidget(IziAircoApp(services: services));
    expect(find.text('iziAirco'), findsOneWidget);
    expect(find.text('No air conditioners yet'), findsOneWidget);
    expect(find.text('macOS · ${CoreBuildInfo.label}'), findsOneWidget);
  });

  test('every Flutter target platform maps to a host', () {
    expect(HostPlatform.values, contains(currentHost()));
  });
}
