import 'package:flutter/material.dart';

/// How full the colour of a subtitle box over the English text is (0..1) for the
/// background [opacity] (0..1) in the styles with an edge of light: 1 is opaque,
/// every step of "Arka plan saydamlığı" shows, and at full transparency enough
/// is left for the translation to be read. The TV app draws the same
/// (SubtitleBoxStyle.alpha).
double coverBoxTint(double opacity) => 0.6 + 0.4 * opacity.clamp(0.0, 1.0);

/// The same for a subtitle in its own box, with nothing under it to hide.
double subtitleBoxTint(double opacity) => 0.3 + 0.7 * opacity.clamp(0.0, 1.0);

/// "Kutup ışığı": the subtitle background colour with a thin edge of light
/// running from turquoise over blue to violet, its glow falling a little into
/// the box, and a breath of the same light in two corners. The TV app draws the
/// same (AuroraDrawable).
class AuroraSubtitleBox extends StatelessWidget {
  const AuroraSubtitleBox({
    super.key,
    required this.color,
    required this.tint,
    required this.child,
  });

  static const radius = 10.0;

  /// Room between the edge of light and the text.
  static const padding = EdgeInsets.symmetric(horizontal: 9, vertical: 3);

  final Color color;

  /// How full the colour is (0..1): [coverBoxTint] or [subtitleBoxTint].
  final double tint;
  final Widget child;

  @override
  Widget build(BuildContext context) => DecoratedBox(
    decoration: BoxDecoration(
      borderRadius: BorderRadius.circular(radius),
      boxShadow: [
        // Only around the box: under it the shadow would darken a clear one.
        BoxShadow(
          color: Colors.black.withValues(alpha: 0.28 * tint),
          blurRadius: 12,
          offset: const Offset(0, 4),
          blurStyle: BlurStyle.outer,
        ),
      ],
    ),
    child: CustomPaint(
      painter: _AuroraPainter(color.withValues(alpha: tint)),
      child: child,
    ),
  );
}

class _AuroraPainter extends CustomPainter {
  const _AuroraPainter(this.color);

  final Color color;

  static const _turquoise = Color(0xFF36E0C4);
  static const _blue = Color(0xFF5B9DFF);
  static const _violet = Color(0xFFB57BFF);

  @override
  void paint(Canvas canvas, Size size) {
    if (size.isEmpty) return;
    final rect = Offset.zero & size;
    final r = AuroraSubtitleBox.radius.clamp(0.0, size.shortestSide / 2);
    final box = RRect.fromRectAndRadius(rect, Radius.circular(r));
    canvas.drawRRect(box, Paint()..color = color);
    // Light in the top left and bottom right corners.
    final reach = size.width * 0.45 > size.height
        ? size.width * 0.45
        : size.height;
    void corner(Offset at, Color light) => canvas.drawRRect(
      box,
      Paint()
        ..shader = RadialGradient(
          colors: [light.withValues(alpha: 0.25), light.withValues(alpha: 0)],
        ).createShader(Rect.fromCircle(center: at, radius: reach)),
    );
    corner(rect.topLeft, _turquoise);
    corner(rect.bottomRight, _violet);
    // The edge: its glow first, then the crisp line.
    void edge(double width, double alpha) => canvas.drawRRect(
      box.deflate(width / 2),
      Paint()
        ..style = PaintingStyle.stroke
        ..strokeWidth = width
        ..shader = LinearGradient(
          begin: Alignment.topLeft,
          end: Alignment.bottomRight,
          colors: [
            for (final light in const [_turquoise, _blue, _violet])
              light.withValues(alpha: alpha),
          ],
        ).createShader(rect),
    );
    // Strokes over one another: the glow fades into the box without a step.
    for (final width in const [7.0, 6.0, 5.0, 4.0, 3.0, 2.0]) {
      edge(width, 0.08);
    }
    edge(1.5, 0.92);
  }

  @override
  bool shouldRepaint(_AuroraPainter oldDelegate) => oldDelegate.color != color;
}
