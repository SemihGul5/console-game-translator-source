import 'package:flutter/foundation.dart';

/// The PS5 itself ends Remote Play when the linked account is the one playing.
/// Told after the second time, as a single close can have any reason.
class Ps5AccountHint extends ValueNotifier<bool> {
  Ps5AccountHint() : super(false);

  static final instance = Ps5AccountHint();
  static const _window = Duration(minutes: 15);

  static const text =
      'PS5 bağlantıyı kapatıyor. Büyük olasılıkla telefona bağladığın hesapla oynuyorsun. PS5’te ana hesabına geç; bağladığın zaten ana hesabınsa ikinci bir hesap bağla.';

  DateTime? _firstClose;

  /// [reason] is chiaki's; "Remote has disconnected…" means the PS5 closed it.
  void closed(String reason, {DateTime? now}) {
    if (!reason.toLowerCase().startsWith('remote has disconnected')) return;
    final time = now ?? DateTime.now();
    final first = _firstClose;
    if (first == null || time.difference(first) > _window) {
      _firstClose = time;
    } else {
      value = true;
    }
  }

  void clear() {
    _firstClose = null;
    value = false;
  }
}
