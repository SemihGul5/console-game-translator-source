import 'package:flutter/widgets.dart';

import 'l10n/app_language.dart';

class AppBranding {
  static const englishName = 'Console Game Translator';
  static const turkishName = 'Oyun Çevirmeni';
  static const arabicName = 'مترجم ألعاب الكونسول';
  static const thaiName = 'ตัวแปลเกมคอนโซล';
  static const hungarianName = 'Konzoljáték-fordító';
  static const persianName = 'مترجم بازی کنسول';
  static const internationalIcon = 'assets/branding/app_icon_all.png';
  static const turkishIcon = 'assets/branding/app_icon_tr.png';
  static const arabicIcon = 'assets/branding/app_icon_ar.png';
  static const thaiIcon = 'assets/branding/app_icon_th.png';

  static String iconOf(BuildContext context) =>
      switch (_deviceLocale(context).languageCode) {
        'tr' => turkishIcon,
        'ar' => arabicIcon,
        'th' => thaiIcon,
        _ => internationalIcon,
      };

  static String nameOf(BuildContext context) =>
      switch (_deviceLocale(context).languageCode) {
        'tr' => turkishName,
        'ar' => arabicName,
        'th' => thaiName,
        'hu' => hungarianName,
        'fa' => persianName,
        _ => englishName,
      };

  static Locale resolveLocale(
    Locale? locale,
    Iterable<Locale> supportedLocales,
  ) => AppLanguage.resolve(locale);

  static Locale _deviceLocale(BuildContext context) =>
      AppLanguageScope.maybeOf(context)?.systemLocale ??
      Localizations.localeOf(context);
}
