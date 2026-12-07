import 'package:flutter/material.dart';

import '../l10n/app_localizations.dart';
import '../services/access_service.dart';
import 'google_logo.dart';

/// Asks which account to sign in with. Android has only Google, so it returns
/// Google at once; iPhone also offers Sign in with Apple (guideline 4.8).
Future<AccountProvider?> chooseAccountProvider(BuildContext context) async {
  if (!AccessService.appleSignInAvailable) return AccountProvider.google;
  return showModalBottomSheet<AccountProvider>(
    context: context,
    useSafeArea: true,
    backgroundColor: const Color(0xFF13202E),
    builder: (context) => Padding(
      padding: const EdgeInsets.fromLTRB(20, 18, 20, 24),
      child: Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Text(
            context.tr("Giriş yöntemini seç"),
            style: const TextStyle(fontSize: 17, fontWeight: FontWeight.w700),
          ),
          const SizedBox(height: 16),
          FilledButton.icon(
            onPressed: () => Navigator.pop(context, AccountProvider.apple),
            style: FilledButton.styleFrom(
              backgroundColor: Colors.white,
              foregroundColor: Colors.black,
              minimumSize: const Size.fromHeight(48),
            ),
            icon: const Icon(Icons.apple, size: 22),
            label: Text(context.tr("Apple ile giriş yap")),
          ),
          const SizedBox(height: 10),
          FilledButton.icon(
            onPressed: () => Navigator.pop(context, AccountProvider.google),
            // Google's dark sign-in button style with the official G.
            style: FilledButton.styleFrom(
              backgroundColor: const Color(0xFF131314),
              foregroundColor: const Color(0xFFE3E3E3),
              side: const BorderSide(color: Color(0xFF8E918F)),
              minimumSize: const Size.fromHeight(48),
            ),
            icon: const GoogleLogo(size: 20),
            label: Text(context.tr("Google ile giriş yap")),
          ),
        ],
      ),
    ),
  );
}
