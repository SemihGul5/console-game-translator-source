import 'package:flutter/material.dart';

import '../l10n/app_localizations.dart';

/// Under "this phone may not download the game pack" while nobody is signed
/// in: a purchase of this phone's store account comes back with "Geri yükle"
/// (also when the app account is forgotten), one of the app account by signing in.
class AccountHelpButtons extends StatelessWidget {
  const AccountHelpButtons({
    super.key,
    required this.onRestore,
    required this.onSignIn,
  });

  /// Null while a restore runs.
  final VoidCallback? onRestore;
  final VoidCallback onSignIn;

  @override
  Widget build(BuildContext context) => Wrap(
    spacing: 8,
    children: [
      TextButton.icon(
        onPressed: onRestore,
        icon: const Icon(Icons.restore_rounded, size: 18),
        label: Text(context.tr('Geri yükle')),
      ),
      TextButton.icon(
        onPressed: onSignIn,
        icon: const Icon(Icons.login_rounded, size: 18),
        label: Text(context.tr('Giriş yap')),
      ),
    ],
  );
}
