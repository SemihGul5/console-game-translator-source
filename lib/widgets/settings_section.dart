import 'package:flutter/material.dart';

const settingsPanel = Color(0xFF131A2B);
const settingsMuted = Color(0xFF929DB4);
const settingsAccent = Color(0xFF4DE2D0);

class SettingsPageHeader extends StatelessWidget {
  const SettingsPageHeader({
    super.key,
    required this.title,
    required this.description,
  });

  final String title;
  final String description;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.only(top: 6, bottom: 26),
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(
          title,
          style: const TextStyle(fontSize: 28, fontWeight: FontWeight.w800),
        ),
        const SizedBox(height: 8),
        Text(
          description,
          style: const TextStyle(
            color: settingsMuted,
            fontSize: 13,
            height: 1.5,
          ),
        ),
      ],
    ),
  );
}

class SettingsSection extends StatelessWidget {
  const SettingsSection({
    super.key,
    required this.title,
    required this.children,
  });

  final String title;
  final List<Widget> children;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.only(bottom: 24),
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Padding(
          padding: const EdgeInsetsDirectional.only(start: 4, bottom: 10),
          child: Text(
            title,
            style: const TextStyle(fontSize: 14, fontWeight: FontWeight.w700),
          ),
        ),
        Material(
          color: settingsPanel,
          shape: RoundedRectangleBorder(
            borderRadius: BorderRadius.circular(20),
            side: const BorderSide(color: Color(0xFF293249)),
          ),
          clipBehavior: Clip.antiAlias,
          child: Column(
            children: [
              for (var index = 0; index < children.length; index++) ...[
                if (index > 0)
                  const Divider(
                    height: 1,
                    indent: 64,
                    color: Color(0xFF293249),
                  ),
                children[index],
              ],
            ],
          ),
        ),
      ],
    ),
  );
}

class SettingsEntry extends StatelessWidget {
  const SettingsEntry({
    super.key,
    required this.icon,
    required this.title,
    this.subtitle,
    this.onTap,
    this.trailing,
    this.color = settingsAccent,
  });

  final IconData icon;
  final String title;
  final String? subtitle;
  final VoidCallback? onTap;
  final Widget? trailing;
  final Color color;

  @override
  Widget build(BuildContext context) => ListTile(
    onTap: onTap,
    contentPadding: const EdgeInsets.symmetric(horizontal: 16, vertical: 6),
    leading: Container(
      width: 38,
      height: 38,
      decoration: BoxDecoration(
        color: color.withValues(alpha: 0.1),
        borderRadius: BorderRadius.circular(12),
      ),
      child: Icon(icon, color: color, size: 20),
    ),
    title: Text(
      title,
      style: const TextStyle(fontSize: 14, fontWeight: FontWeight.w500),
    ),
    subtitle: subtitle == null
        ? null
        : Text(
            subtitle!,
            style: const TextStyle(
              color: settingsMuted,
              fontSize: 12,
              height: 1.45,
            ),
          ),
    trailing:
        trailing ??
        (onTap == null
            ? null
            : const Icon(
                Icons.chevron_right_rounded,
                color: settingsMuted,
                size: 20,
              )),
  );
}

/// A setting turned on and off right in the list: the switch sits beside the
/// title, a tap on the row flips it too, and while it is on its [options]
/// open below the row. [footer] stays under the row either way.
class SettingsToggleEntry extends StatelessWidget {
  const SettingsToggleEntry({
    super.key,
    required this.icon,
    required this.title,
    this.subtitle,
    required this.value,
    required this.onChanged,
    this.switchKey,
    this.color = settingsAccent,
    this.options,
    this.footer,
  });

  final IconData icon;
  final String title;
  final String? subtitle;
  final bool value;

  /// Null while the settings are loading: the switch is shown but disabled.
  final ValueChanged<bool>? onChanged;
  final Key? switchKey;
  final Color color;
  final Widget? options;
  final Widget? footer;

  @override
  Widget build(BuildContext context) {
    final onChanged = this.onChanged;
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        SettingsEntry(
          icon: icon,
          title: title,
          subtitle: subtitle,
          color: color,
          onTap: onChanged == null ? null : () => onChanged(!value),
          trailing: Switch.adaptive(
            key: switchKey,
            value: value,
            activeThumbColor: settingsAccent,
            activeTrackColor: settingsAccent.withValues(alpha: 0.45),
            onChanged: onChanged,
          ),
        ),
        if (footer != null)
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 12),
            child: footer,
          ),
        AnimatedSize(
          duration: const Duration(milliseconds: 220),
          curve: Curves.easeOutCubic,
          alignment: Alignment.topCenter,
          child: value && options != null
              ? Container(
                  margin: const EdgeInsets.fromLTRB(14, 0, 14, 14),
                  padding: const EdgeInsets.fromLTRB(10, 6, 10, 8),
                  decoration: BoxDecoration(
                    color: const Color(0xFF0E1524),
                    borderRadius: BorderRadius.circular(14),
                    border: Border.all(color: const Color(0xFF222B40)),
                  ),
                  child: options,
                )
              : const SizedBox(width: double.infinity),
        ),
      ],
    );
  }
}
