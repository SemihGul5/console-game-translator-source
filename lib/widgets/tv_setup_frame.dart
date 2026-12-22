import 'package:flutter/material.dart';

const _accent = Color(0xFF4DE2D0);

/// The window of every TV setup (Android TV, LG, Samsung): the same width,
/// corners and title, so changing the TV type does not change its size.
class TvSetupFrame extends StatelessWidget {
  const TvSetupFrame({
    super.key,
    required this.title,
    required this.content,
    required this.actions,
  });

  final String title;
  final List<Widget> content;
  final List<Widget> actions;

  @override
  Widget build(BuildContext context) => AlertDialog(
    backgroundColor: const Color(0xFF131A2B),
    shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(24)),
    insetPadding: const EdgeInsets.symmetric(horizontal: 18, vertical: 24),
    titlePadding: const EdgeInsets.fromLTRB(22, 20, 22, 0),
    contentPadding: const EdgeInsets.fromLTRB(22, 14, 22, 4),
    actionsPadding: const EdgeInsets.fromLTRB(16, 6, 16, 14),
    title: Row(
      children: [
        Container(
          width: 36,
          height: 36,
          decoration: BoxDecoration(
            color: _accent.withValues(alpha: 0.12),
            borderRadius: BorderRadius.circular(11),
          ),
          child: const Icon(
            Icons.cast_connected_rounded,
            color: _accent,
            size: 19,
          ),
        ),
        const SizedBox(width: 11),
        Expanded(
          child: Text(
            title,
            style: const TextStyle(fontSize: 18, fontWeight: FontWeight.w800),
          ),
        ),
      ],
    ),
    content: SizedBox(
      // Phones: the whole width between the insets. Tablets stop here.
      width: 560,
      child: SingleChildScrollView(
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: content,
        ),
      ),
    ),
    actions: actions,
  );
}
