import 'package:flutter/foundation.dart';
import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../l10n/app_localizations.dart';
import '../services/app_links.dart';
import 'settings_section.dart';

const _channel = MethodChannel(
  'com.abrebostudio.consolegametranslator/problem_report',
);

/// "Sorun bildir": opens a ready e-mail to the developer with the technical
/// record of this run; the user sends it. [problem] is what was on the screen,
/// in the app's own words (no user data); without it the user writes what
/// happened.
Future<void> reportProblem(BuildContext context, {String? problem}) async {
  final written = await showDialog<String>(
    context: context,
    builder: (_) => _ReportDialog(askWhat: problem == null),
  );
  if (written == null || !context.mounted) return;
  Map<String, dynamic>? details;
  try {
    details = await _channel.invokeMapMethod<String, dynamic>('details');
  } on PlatformException {
    // The user's own words are still worth sending.
  } on MissingPluginException {
    // Same.
  }
  if (!context.mounted) return;
  final subject = context.tr('Sorun bildirimi');
  final facts = [
    for (final key in ['app', 'device', 'console'])
      if (details?[key] != null) '${details![key]}',
  ].join(' • ');
  final body = [
    '${context.tr('Ne oldu?')}\n$written\n\n---',
    ?problem,
    if (facts.isNotEmpty) facts,
    if (details?['log'] != null) '${details!['log']}',
  ].join('\n');
  await AppLinks.contactSupport(
    context,
    subject: subject,
    body: body,
    copyText: '$subject\n\n$body',
  );
}

/// Gives back what the user wrote (empty when not asked), or null.
class _ReportDialog extends StatefulWidget {
  const _ReportDialog({required this.askWhat});
  final bool askWhat;

  @override
  State<_ReportDialog> createState() => _ReportDialogState();
}

class _ReportDialogState extends State<_ReportDialog> {
  final _what = TextEditingController();

  @override
  void dispose() {
    _what.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => AlertDialog(
    backgroundColor: const Color(0xFF151D33),
    scrollable: true,
    title: Text(context.tr('Sorunu bize bildir')),
    content: Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        if (widget.askWhat) ...[
          TextField(
            controller: _what,
            minLines: 2,
            maxLines: 5,
            maxLength: 400,
            textCapitalization: TextCapitalization.sentences,
            onChanged: (_) => setState(() {}),
            decoration: InputDecoration(
              labelText: context.tr('Ne oldu?'),
              hintText: context.tr(
                'Örneğin: görüntü donuyor, çeviri gecikiyor',
              ),
              hintMaxLines: 2,
              alignLabelWithHint: true,
              border: const OutlineInputBorder(),
            ),
          ),
          const SizedBox(height: 8),
        ],
        Text(
          context.tr(
            'E-posta uygulaman açılır; hazırlanan e-postayı göndermen yeterli. İçinde bağlantı adımları, telefon modeli ve uygulama sürümü bulunur. Şifren, hesap adın ve oyundaki yazılar bulunmaz.',
          ),
          style: const TextStyle(color: Color(0xFF9FABC6), height: 1.5),
        ),
      ],
    ),
    actions: [
      TextButton(
        onPressed: () => Navigator.pop(context),
        child: Text(context.tr('Vazgeç')),
      ),
      FilledButton(
        onPressed: widget.askWhat && _what.text.trim().isEmpty
            ? null
            : () => Navigator.pop(context, _what.text.trim()),
        child: Text(context.tr('E-postayı aç')),
      ),
    ],
  );
}

class ProblemReportButton extends StatelessWidget {
  const ProblemReportButton({super.key, this.problem});

  /// Null: the user is asked what happened.
  final String? problem;

  static bool get supported =>
      !kIsWeb && defaultTargetPlatform == TargetPlatform.android;

  @override
  Widget build(BuildContext context) => TextButton.icon(
    onPressed: () => reportProblem(context, problem: problem),
    icon: const Icon(Icons.outgoing_mail, size: 18),
    label: Text(context.tr('Sorun bildir')),
  );
}

/// On the profile page: for everything that shows no error.
class ProblemReportEntry extends StatelessWidget {
  const ProblemReportEntry({super.key});

  @override
  Widget build(BuildContext context) => SettingsEntry(
    icon: Icons.outgoing_mail,
    title: context.tr('Sorun bildir'),
    subtitle: context.tr(
      'Ne olduğunu yaz, teknik kayıtla birlikte bize ulaşsın',
    ),
    onTap: () => reportProblem(context),
  );
}
