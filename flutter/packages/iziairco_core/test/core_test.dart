import 'package:iziairco_core/iziairco_core.dart';
import 'package:test/test.dart';

void main() {
  test('build info identifies a proof-of-concept build', () {
    expect(CoreBuildInfo.version, startsWith('0.6.0-dev'));
    expect(CoreBuildInfo.label, '${CoreBuildInfo.version} (poc)');
  });

  group('ManualClock', () {
    test('only moves when advanced', () {
      final clock = ManualClock(DateTime.utc(2026, 12, 19, 8));
      expect(clock.elapsed(), Duration.zero);
      clock.advance(const Duration(seconds: 30));
      expect(clock.now(), DateTime.utc(2026, 12, 19, 8, 0, 30));
      expect(clock.elapsed(), const Duration(seconds: 30));
    });

    test('rejects negative steps', () {
      final clock = ManualClock(DateTime.utc(2026));
      expect(
        () => clock.advance(const Duration(seconds: -1)),
        throwsArgumentError,
      );
      expect(clock.elapsed(), Duration.zero);
    });
  });

  test('SystemClock elapsed time is monotonic', () {
    final clock = SystemClock();
    final first = clock.elapsed();
    expect(clock.elapsed(), greaterThanOrEqualTo(first));
  });
}
