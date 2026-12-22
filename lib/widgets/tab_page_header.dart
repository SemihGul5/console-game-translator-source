import 'package:flutter/material.dart';

/// The title of every bottom-bar tab but the home page: the same size, place
/// and description on each, with the tab's own [actions] beside the title.
/// The home page writes the app's name in the same [titleStyle].
class TabPageHeader extends StatelessWidget {
  const TabPageHeader({
    super.key,
    required this.title,
    required this.description,
    this.actions = const [],
  });

  final String title;
  final String description;
  final List<Widget> actions;

  static const titleStyle = TextStyle(
    fontSize: 24,
    height: 1.25,
    fontWeight: FontWeight.w800,
  );

  /// The title row's height, that of a button, with or without [actions].
  static const _rowHeight = kMinInteractiveDimension;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.only(bottom: 18),
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        // The actions move below the title where they do not fit beside it.
        Wrap(
          alignment: WrapAlignment.spaceBetween,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            ConstrainedBox(
              constraints: const BoxConstraints(minHeight: _rowHeight),
              child: Row(
                mainAxisSize: MainAxisSize.min,
                children: [
                  Flexible(
                    child: Semantics(
                      header: true,
                      child: Text(title, style: titleStyle),
                    ),
                  ),
                ],
              ),
            ),
            if (actions.isNotEmpty)
              Row(mainAxisSize: MainAxisSize.min, children: actions),
          ],
        ),
        Text(
          description,
          style: const TextStyle(
            color: Color(0xFF929DB4),
            fontSize: 13,
            height: 1.5,
          ),
        ),
      ],
    ),
  );
}
