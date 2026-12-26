import 'package:flutter/material.dart';

import '../l10n/app_localizations.dart';

/// PS5 / Xbox, joined to the top of the connection card on the home page.
class ConsoleTabs extends StatelessWidget {
  const ConsoleTabs({
    super.key,
    required this.xbox,
    required this.onChanged,
    required this.color,
    required this.border,
  });

  final bool xbox;
  final ValueChanged<bool> onChanged;

  /// The card's colours, so that the chosen tab and the card are one piece.
  final Color color;
  final Color border;

  static const xboxGreen = Color(0xFF3FB950);

  @override
  Widget build(BuildContext context) => Row(
    children: [
      Expanded(child: _tab(context, 'PS5', false, const Color(0xFF3D9BEF))),
      const SizedBox(width: 6),
      Expanded(child: _tab(context, 'Xbox', true, xboxGreen)),
    ],
  );

  Widget _tab(BuildContext context, String name, bool isXbox, Color accent) {
    final chosen = xbox == isXbox;
    const radius = BorderRadius.vertical(top: Radius.circular(16));
    return Semantics(
      selected: chosen,
      button: true,
      child: Material(
        color: chosen ? color : color.withValues(alpha: 0.35),
        borderRadius: radius,
        clipBehavior: Clip.antiAlias,
        child: InkWell(
          onTap: chosen ? null : () => onChanged(isXbox),
          child: Container(
            constraints: const BoxConstraints(minHeight: 46),
            // Open below: the chosen tab runs into its card.
            foregroundDecoration: chosen
                ? BoxDecoration(
                    borderRadius: radius,
                    border: Border(
                      top: BorderSide(color: border),
                      left: BorderSide(color: border),
                      right: BorderSide(color: border),
                    ),
                  )
                : null,
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                Container(
                  height: 3,
                  color: chosen ? accent : Colors.transparent,
                ),
                Padding(
                  padding: const EdgeInsets.symmetric(
                    horizontal: 8,
                    vertical: 10,
                  ),
                  child: Wrap(
                    alignment: WrapAlignment.center,
                    crossAxisAlignment: WrapCrossAlignment.center,
                    spacing: 7,
                    children: [
                      Text(
                        name,
                        style: TextStyle(
                          fontSize: 14,
                          fontWeight: FontWeight.w800,
                          color: chosen
                              ? Colors.white
                              : const Color(0xFF929DB4),
                        ),
                      ),
                      if (isXbox)
                        Container(
                          padding: const EdgeInsets.symmetric(
                            horizontal: 6,
                            vertical: 2,
                          ),
                          decoration: BoxDecoration(
                            color: accent.withValues(alpha: 0.16),
                            borderRadius: BorderRadius.circular(6),
                          ),
                          child: Text(
                            context.tr('BETA'),
                            style: TextStyle(
                              color: accent,
                              fontSize: 9,
                              fontWeight: FontWeight.w900,
                              letterSpacing: 0.6,
                            ),
                          ),
                        ),
                    ],
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}
