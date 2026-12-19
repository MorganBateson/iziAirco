/// Brand-neutral, UI-independent iziAirco core (pure Dart).
///
/// Architecture rule (060-POC-01): no Flutter, no platform plugins and no brand
/// specifics in this package. Brands are described by declarative profiles that
/// the core validates; profiles can never bypass the core's safety policy.
library;

export 'src/build_info.dart';
export 'src/clock.dart';
