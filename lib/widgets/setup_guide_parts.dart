import 'package:flutter/material.dart';
import 'package:flutter/services.dart';

import '../l10n/app_localizations.dart';
import '../services/lan_tv_address.dart';

/// The setup guide's building blocks.
abstract final class SetupColors {
  static const background = Color(0xFF0A0F1E);
  static const panel = Color(0xFF151D33);
  static const accent = Color(0xFF2B6BF0);
  static const cyan = Color(0xFF8AB6FF);
  static const ready = Color(0xFF4FD995);
  static const amber = Color(0xFFFFC56D);
  static const text = Color(0xFFDCE4F2);
  static const muted = Color(0xFFB1BEDE);
  static const border = Color(0xFF2A3654);
}

/// "Adım 2 / 5" over one bar per step.
class SetupStepBar extends StatelessWidget {
  const SetupStepBar({super.key, required this.index, required this.done});
  final int index;
  final List<bool> done;

  @override
  Widget build(BuildContext context) => Column(
    crossAxisAlignment: CrossAxisAlignment.start,
    children: [
      Text(
        context.tr('Adım {0} / {1}', [index + 1, done.length]),
        style: const TextStyle(
          color: SetupColors.cyan,
          fontWeight: FontWeight.w700,
        ),
      ),
      const SizedBox(height: 8),
      Row(
        children: [
          for (final (i, ready) in done.indexed) ...[
            if (i > 0) const SizedBox(width: 6),
            Expanded(
              child: Container(
                height: 6,
                decoration: BoxDecoration(
                  color: i == index
                      ? SetupColors.accent
                      : ready
                      ? SetupColors.cyan
                      : SetupColors.border,
                  borderRadius: BorderRadius.circular(3),
                ),
              ),
            ),
          ],
        ],
      ),
    ],
  );
}

class SetupTitle extends StatelessWidget {
  const SetupTitle(this.title, this.body, {super.key});
  final String title;
  final String? body;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.only(bottom: 20),
    child: Column(
      crossAxisAlignment: CrossAxisAlignment.start,
      children: [
        Text(
          title,
          style: const TextStyle(
            fontSize: 25,
            fontWeight: FontWeight.w800,
            height: 1.25,
          ),
        ),
        if (body != null) ...[
          const SizedBox(height: 10),
          Text(
            body!,
            style: const TextStyle(
              color: SetupColors.text,
              fontSize: 16,
              height: 1.5,
            ),
          ),
        ],
      ],
    ),
  );
}

class SetupHeading extends StatelessWidget {
  const SetupHeading(this.text, {super.key});
  final String text;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.only(bottom: 8),
    child: Text(
      text,
      style: const TextStyle(
        color: SetupColors.muted,
        fontWeight: FontWeight.w700,
      ),
    ),
  );
}

class SetupChoice extends StatelessWidget {
  const SetupChoice({
    super.key,
    required this.title,
    this.detail,
    this.beta = false,
    required this.selected,
    required this.onTap,
  });
  final String title;
  final String? detail;
  final bool beta;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.only(bottom: 8),
    child: Semantics(
      inMutuallyExclusiveGroup: true,
      checked: selected,
      child: Material(
        color: selected ? const Color(0xFF1E3A86) : SetupColors.panel,
        shape: RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(16),
          side: BorderSide(
            color: selected ? SetupColors.accent : SetupColors.border,
            width: selected ? 2 : 1,
          ),
        ),
        clipBehavior: Clip.antiAlias,
        child: InkWell(
          onTap: onTap,
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 14),
            child: Row(
              children: [
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        beta ? '$title (Beta)' : title,
                        style: const TextStyle(
                          fontSize: 16,
                          fontWeight: FontWeight.w700,
                        ),
                      ),
                      if (detail != null) ...[
                        const SizedBox(height: 3),
                        Text(
                          detail!,
                          style: const TextStyle(
                            color: SetupColors.muted,
                            fontSize: 13,
                          ),
                        ),
                      ],
                    ],
                  ),
                ),
                const SizedBox(width: 10),
                Icon(
                  selected
                      ? Icons.radio_button_checked_rounded
                      : Icons.radio_button_off_rounded,
                  color: selected ? SetupColors.cyan : SetupColors.muted,
                ),
              ],
            ),
          ),
        ),
      ),
    ),
  );
}

class SetupNumbered extends StatelessWidget {
  const SetupNumbered(this.lines, {super.key, this.first = 1});
  final List<String> lines;
  final int first;

  @override
  Widget build(BuildContext context) => Column(
    children: [
      for (final (index, line) in lines.indexed)
        Padding(
          padding: const EdgeInsets.only(bottom: 14),
          child: Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            children: [
              Container(
                constraints: const BoxConstraints(minWidth: 28, minHeight: 28),
                padding: const EdgeInsets.all(3),
                alignment: Alignment.center,
                decoration: BoxDecoration(
                  color: SetupColors.cyan.withValues(alpha: 0.14),
                  shape: BoxShape.circle,
                ),
                child: Text(
                  '${first + index}',
                  style: const TextStyle(
                    color: SetupColors.cyan,
                    fontWeight: FontWeight.w800,
                  ),
                ),
              ),
              const SizedBox(width: 12),
              Expanded(
                child: Padding(
                  padding: const EdgeInsets.only(top: 3),
                  child: Text(
                    line,
                    style: const TextStyle(
                      color: SetupColors.text,
                      fontSize: 15.5,
                      height: 1.45,
                    ),
                  ),
                ),
              ),
            ],
          ),
        ),
    ],
  );
}

class SetupBullet extends StatelessWidget {
  const SetupBullet(this.text, {super.key});
  final String text;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.only(bottom: 12),
    child: Text(
      text,
      style: const TextStyle(
        color: SetupColors.text,
        fontSize: 15,
        height: 1.45,
      ),
    ),
  );
}

class _IconText extends StatelessWidget {
  const _IconText(this.icon, this.text, this.color, {this.bold = false});
  final IconData icon;
  final String text;
  final Color color;
  final bool bold;

  @override
  Widget build(BuildContext context) => Row(
    crossAxisAlignment: CrossAxisAlignment.start,
    children: [
      Icon(icon, color: color, size: 21),
      const SizedBox(width: 10),
      Expanded(
        child: Text(
          text,
          style: TextStyle(
            color: color,
            fontSize: 14.5,
            height: 1.4,
            fontWeight: bold ? FontWeight.w700 : FontWeight.w400,
          ),
        ),
      ),
    ],
  );
}

class SetupHint extends StatelessWidget {
  const SetupHint(this.icon, this.text, {super.key});
  final IconData icon;
  final String text;

  @override
  Widget build(BuildContext context) => _IconText(
    icon,
    text,
    SetupColors.muted,
  );
}

class _Box extends StatelessWidget {
  const _Box({required this.color, required this.child});
  final Color color;
  final Widget child;

  @override
  Widget build(BuildContext context) => Container(
    padding: const EdgeInsets.all(14),
    decoration: BoxDecoration(
      color: color.withValues(alpha: 0.12),
      borderRadius: BorderRadius.circular(15),
      border: Border.all(color: color.withValues(alpha: 0.5)),
    ),
    child: child,
  );
}

class SetupWarning extends StatelessWidget {
  const SetupWarning(this.text, {super.key});
  final String text;

  @override
  Widget build(BuildContext context) => _Box(
    color: SetupColors.amber,
    child: _IconText(
      Icons.warning_amber_rounded,
      text,
      SetupColors.amber,
      bold: true,
    ),
  );
}

class SetupDone extends StatelessWidget {
  const SetupDone(this.text, {super.key});
  final String text;

  @override
  Widget build(BuildContext context) => _Box(
    color: SetupColors.cyan,
    child: _IconText(
      Icons.check_circle_rounded,
      text,
      SetupColors.ready,
      bold: true,
    ),
  );
}

class SetupError extends StatelessWidget {
  const SetupError(this.text, {super.key});
  final String text;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.only(top: 14),
    child: Semantics(
      liveRegion: true,
      child: _Box(
        color: Colors.orangeAccent,
        child: _IconText(
          Icons.error_outline_rounded,
          text,
          Colors.orangeAccent,
        ),
      ),
    ),
  );
}

class SetupPrimaryButton extends StatelessWidget {
  const SetupPrimaryButton({
    super.key,
    required this.label,
    this.busy = false,
    required this.onPressed,
  });
  final String label;
  final bool busy;
  final VoidCallback? onPressed;

  @override
  Widget build(BuildContext context) => FilledButton(
    onPressed: onPressed,
    style: FilledButton.styleFrom(
      backgroundColor: SetupColors.accent,
      foregroundColor: Colors.white,
      minimumSize: const Size.fromHeight(56),
      padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 12),
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(16)),
    ),
    child: Row(
      mainAxisAlignment: MainAxisAlignment.center,
      children: [
        if (busy) ...[
          const SizedBox(
            width: 18,
            height: 18,
            child: CircularProgressIndicator(strokeWidth: 2),
          ),
          const SizedBox(width: 12),
        ],
        Flexible(
          child: Text(
            label,
            textAlign: TextAlign.center,
            style: const TextStyle(fontSize: 17, fontWeight: FontWeight.w700),
          ),
        ),
      ],
    ),
  );
}

class SetupOutlinedButton extends StatelessWidget {
  const SetupOutlinedButton({
    super.key,
    required this.icon,
    required this.label,
    required this.onPressed,
  });
  final IconData icon;
  final String label;
  final VoidCallback onPressed;

  @override
  Widget build(BuildContext context) => OutlinedButton.icon(
    onPressed: onPressed,
    icon: Icon(icon, size: 20),
    label: Text(label),
    style: OutlinedButton.styleFrom(
      foregroundColor: SetupColors.cyan,
      side: BorderSide(color: SetupColors.cyan.withValues(alpha: 0.5)),
      minimumSize: const Size.fromHeight(48),
      shape: RoundedRectangleBorder(borderRadius: BorderRadius.circular(14)),
    ),
  );
}

class SetupLink extends StatelessWidget {
  const SetupLink({super.key, required this.label, required this.onTap});
  final String label;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) => Align(
    alignment: AlignmentDirectional.centerStart,
    child: TextButton(
      onPressed: onTap,
      style: TextButton.styleFrom(
        foregroundColor: SetupColors.cyan,
        padding: const EdgeInsets.symmetric(vertical: 12, horizontal: 2),
      ),
      child: Text(label),
    ),
  );
}

class SetupSheetButton extends StatelessWidget {
  const SetupSheetButton({
    super.key,
    required this.icon,
    required this.label,
    required this.onTap,
  });
  final IconData icon;
  final String label;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) => ListTile(
    contentPadding: EdgeInsets.zero,
    leading: Icon(icon, color: SetupColors.cyan),
    title: Text(label),
    onTap: onTap,
  );
}

class SetupTile extends StatelessWidget {
  const SetupTile({
    super.key,
    required this.icon,
    required this.title,
    required this.detail,
    this.busy = false,
    this.done = false,
    this.onTap,
  });
  final IconData icon;
  final String title;
  final String detail;
  final bool busy;
  final bool done;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) => Padding(
    padding: const EdgeInsets.only(bottom: 8),
    child: Material(
      color: SetupColors.panel,
      shape: RoundedRectangleBorder(
        borderRadius: BorderRadius.circular(16),
        side: const BorderSide(color: SetupColors.border),
      ),
      clipBehavior: Clip.antiAlias,
      // Not a ListTile: its height is measured too small for large letters.
      child: InkWell(
        onTap: onTap,
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 12),
          child: Row(
            children: [
              Icon(icon, color: SetupColors.cyan),
              const SizedBox(width: 14),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      title,
                      style: const TextStyle(
                        fontSize: 16,
                        fontWeight: FontWeight.w700,
                      ),
                    ),
                    const SizedBox(height: 2),
                    Text(
                      detail,
                      style: const TextStyle(color: SetupColors.muted),
                    ),
                  ],
                ),
              ),
              const SizedBox(width: 10),
              if (busy)
                const SizedBox(
                  width: 20,
                  height: 20,
                  child: CircularProgressIndicator(strokeWidth: 2),
                )
              else if (done)
                const Icon(Icons.check_circle_rounded, color: SetupColors.ready)
              else if (onTap != null)
                const Icon(Icons.chevron_right_rounded),
            ],
          ),
        ),
      ),
    ),
  );
}

/// A PS5 or TV found on the network.
class SetupDevice {
  const SetupDevice({
    required this.address,
    required this.name,
    this.asleep = false,
  });
  final String address;
  final String name;
  final bool asleep;
}

/// Shows the search on the network; the address by hand is one tap away.
class SetupDeviceFinder extends StatefulWidget {
  const SetupDeviceFinder({
    super.key,
    required this.searching,
    required this.notFound,
    required this.slow,
    required this.devices,
    required this.selected,
    this.asleep = '',
    required this.onSelect,
    required this.manualLabel,
    required this.manualHint,
    required this.manual,
    this.url = false,
    required this.onManualChanged,
  });

  final String searching;

  /// Shown when the search goes on without a result ([slow]).
  final String notFound;
  final bool slow;
  final List<SetupDevice> devices;
  final String? selected;
  final String asleep;
  final ValueChanged<String> onSelect;
  final String manualLabel;
  final String manualHint;
  final TextEditingController manual;

  /// The address may be a full `wss://` one.
  final bool url;
  final VoidCallback onManualChanged;

  @override
  State<SetupDeviceFinder> createState() => _SetupDeviceFinderState();
}

class _SetupDeviceFinderState extends State<SetupDeviceFinder> {
  late bool _byHand = widget.manual.text.isNotEmpty;

  Future<void> _typeAddress() async {
    setState(() => _byHand = true);
    if (!widget.url) await LanTvAddress.prefill(widget.manual);
  }

  @override
  Widget build(BuildContext context) => Column(
    crossAxisAlignment: CrossAxisAlignment.stretch,
    children: [
      Container(
        padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 12),
        decoration: BoxDecoration(
          color: SetupColors.panel,
          borderRadius: BorderRadius.circular(15),
          border: Border.all(color: SetupColors.border),
        ),
        child: Column(
          children: [
            if (widget.devices.isEmpty)
              Row(
                children: [
                  const SizedBox(
                    width: 18,
                    height: 18,
                    child: CircularProgressIndicator(strokeWidth: 2),
                  ),
                  const SizedBox(width: 12),
                  Expanded(
                    child: Text(
                      widget.slow ? widget.notFound : widget.searching,
                      style: const TextStyle(
                        color: SetupColors.text,
                        height: 1.4,
                      ),
                    ),
                  ),
                ],
              )
            else
              for (final device in widget.devices)
                InkWell(
                  onTap: () => widget.onSelect(device.address),
                  child: Padding(
                    padding: const EdgeInsets.symmetric(vertical: 6),
                    child: Row(
                      children: [
                        Icon(
                          device.address == widget.selected
                              ? Icons.check_circle_rounded
                              : Icons.radio_button_off_rounded,
                          color: SetupColors.ready,
                          size: 21,
                        ),
                        const SizedBox(width: 12),
                        Expanded(
                          child: Column(
                            crossAxisAlignment: CrossAxisAlignment.start,
                            children: [
                              Text(
                                device.name,
                                style: const TextStyle(
                                  fontWeight: FontWeight.w700,
                                ),
                              ),
                              if (device.asleep)
                                Text(
                                  widget.asleep,
                                  style: const TextStyle(
                                    color: SetupColors.amber,
                                    fontSize: 13,
                                  ),
                                ),
                            ],
                          ),
                        ),
                      ],
                    ),
                  ),
                ),
          ],
        ),
      ),
      if (_byHand)
        Padding(
          padding: const EdgeInsets.only(top: 12),
          child: TextField(
            controller: widget.manual,
            textDirection: TextDirection.ltr,
            autocorrect: false,
            // iPhone's URL keyboard hides ":" and digits.
            keyboardType:
                widget.url && Theme.of(context).platform != TargetPlatform.iOS
                ? TextInputType.url
                : LanTvAddress.ipv4Keyboard,
            onChanged: (_) => widget.onManualChanged(),
            decoration: InputDecoration(
              labelText: widget.manualLabel,
              hintText: widget.manualHint,
              border: OutlineInputBorder(
                borderRadius: BorderRadius.circular(14),
              ),
            ),
          ),
        )
      else
        SetupLink(label: widget.manualLabel, onTap: _typeAddress),
      const SizedBox(height: 14),
    ],
  );
}

class SetupCodeField extends StatelessWidget {
  const SetupCodeField({
    super.key,
    required this.controller,
    required this.length,
    required this.label,
    required this.onChanged,
  });
  final TextEditingController controller;
  final int length;
  final String label;
  final VoidCallback onChanged;

  @override
  Widget build(BuildContext context) => TextField(
    controller: controller,
    textDirection: TextDirection.ltr,
    textAlign: TextAlign.center,
    keyboardType: TextInputType.number,
    inputFormatters: [
      FilteringTextInputFormatter.digitsOnly,
      LengthLimitingTextInputFormatter(length),
    ],
    onChanged: (_) => onChanged(),
    style: const TextStyle(
      fontSize: 26,
      fontWeight: FontWeight.w800,
      letterSpacing: 6,
    ),
    decoration: InputDecoration(
      labelText: label,
      floatingLabelBehavior: FloatingLabelBehavior.always,
      border: OutlineInputBorder(borderRadius: BorderRadius.circular(14)),
    ),
  );
}
