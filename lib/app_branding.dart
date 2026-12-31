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
  static const hungarianIcon = 'assets/branding/app_icon_hu.png';
  static const vietnameseIcon = 'assets/branding/app_icon_vi.png';
  static const indonesianIcon = 'assets/branding/app_icon_id.png';
  static const czechIcon = 'assets/branding/app_icon_cs.png';
  static const ukrainianIcon = 'assets/branding/app_icon_uk.png';

  static String iconOf(BuildContext context) =>
      switch (_deviceLocale(context).languageCode) {
        'tr' => turkishIcon,
        'ar' => arabicIcon,
        'th' => thaiIcon,
        'hu' => hungarianIcon,
        'vi' => vietnameseIcon,
        'id' => indonesianIcon,
        'cs' => czechIcon,
        'uk' => ukrainianIcon,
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
