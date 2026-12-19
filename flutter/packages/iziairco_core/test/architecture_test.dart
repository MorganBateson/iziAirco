import 'dart:io';

import 'package:test/test.dart';

/// Guards the 060-POC-01 rule: the core stays pure Dart and brand-neutral.
void main() {
  final lib = Directory('lib');

  Iterable<File> sources() => lib
      .listSync(recursive: true)
      .whereType<File>()
      .where((file) => file.path.endsWith('.dart'));

  test('pubspec has no Flutter or plugin dependency', () {
    final pubspec = File('pubspec.yaml').readAsStringSync();
    expect(pubspec, isNot(contains('flutter')));
    expect(
      pubspec.contains(RegExp(r'^dependencies:', multiLine: true)),
      isFalse,
      reason: 'the core has no runtime dependencies yet; add them deliberately',
    );
  });

  test('sources import neither Flutter nor dart:ui/dart:io', () {
    for (final file in sources()) {
      final text = file.readAsStringSync();
      expect(text, isNot(contains('package:flutter')), reason: file.path);
      expect(text, isNot(contains("'dart:ui'")), reason: file.path);
      expect(
        text,
        isNot(contains("'dart:io'")),
        reason: '${file.path}: I/O belongs behind platform interfaces',
      );
    }
  });

  test('sources contain no brand names', () {
    final brand = RegExp(
      r'\b(mhi|mitsubishi|daikin|gree|wf-?rac)\b',
      caseSensitive: false,
    );
    for (final file in sources()) {
      expect(
        brand.hasMatch(file.readAsStringSync()),
        isFalse,
        reason: file.path,
      );
    }
  });
}
