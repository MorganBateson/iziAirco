/// Injectable time source so that stale/unknown state, cooldowns and
/// Retry-After handling can be tested deterministically in later IZs.
abstract interface class Clock {
  /// Wall-clock time, used only for display and logs.
  DateTime now();

  /// Monotonic time since an arbitrary origin, used for durations.
  Duration elapsed();
}

/// Production clock.
final class SystemClock implements Clock {
  SystemClock() : _watch = Stopwatch()..start();

  final Stopwatch _watch;

  @override
  DateTime now() => DateTime.now();

  @override
  Duration elapsed() => _watch.elapsed;
}

/// Manually advanced clock for tests. Time never moves on its own.
final class ManualClock implements Clock {
  ManualClock(DateTime start) : _now = start;

  DateTime _now;
  Duration _elapsed = Duration.zero;

  @override
  DateTime now() => _now;

  @override
  Duration elapsed() => _elapsed;

  /// Advances both clocks. Negative steps are rejected: monotonic time never goes back.
  void advance(Duration step) {
    if (step.isNegative) {
      throw ArgumentError.value(step, 'step', 'must not be negative');
    }
    _now = _now.add(step);
    _elapsed += step;
  }
}
