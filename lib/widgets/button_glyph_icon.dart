import 'dart:math' as math;

import 'package:flutter/material.dart';

/// A PlayStation face button drawn sharp at any size, as games show it in a
/// tip: a dark disc with a light ring, the symbol in white. Used instead of
/// the small picture cut from the game when the shared code recognised the
/// button (`iconGlyphs`: cross, circle, triangle, square).
class ButtonGlyphIcon extends StatelessWidget {
  const ButtonGlyphIcon({super.key, required this.glyph, required this.size});

  final String glyph;
  final double size;

  @override
  Widget build(BuildContext context) => SizedBox.square(
    dimension: size,
    child: CustomPaint(painter: ButtonGlyphPainter(glyph)),
  );
}

class ButtonGlyphPainter extends CustomPainter {
  const ButtonGlyphPainter(this.glyph);

  final String glyph;

  @override
  void paint(Canvas canvas, Size size) {
    final side = math.min(size.width, size.height);
    final center = Offset(size.width / 2, size.height / 2);
    final radius = side / 2;
    canvas.drawCircle(
      center,
      radius,
      Paint()..color = const Color(0xE6202226),
    );
    canvas.drawCircle(
      center,
      radius - side * 0.04,
      Paint()
        ..color = const Color(0xFFBFC3C8)
        ..style = PaintingStyle.stroke
        ..strokeWidth = side * 0.06,
    );
    final stroke = Paint()
      ..color = const Color(0xFFF5F6F7)
      ..style = PaintingStyle.stroke
      ..strokeWidth = side * 0.085
      ..strokeCap = StrokeCap.round
      ..strokeJoin = StrokeJoin.round;
    // The symbol fills about half the disc, as on the controller.
    final half = side * 0.24;
    switch (glyph) {
      case 'cross':
        canvas.drawLine(
          center + Offset(-half, -half),
          center + Offset(half, half),
          stroke,
        );
        canvas.drawLine(
          center + Offset(half, -half),
          center + Offset(-half, half),
          stroke,
        );
      case 'circle':
        canvas.drawCircle(center, half * 1.05, stroke);
      case 'triangle':
        final path = Path()
          ..moveTo(center.dx, center.dy - half * 1.1)
          ..lineTo(center.dx + half * 1.15, center.dy + half * 0.85)
          ..lineTo(center.dx - half * 1.15, center.dy + half * 0.85)
          ..close();
        canvas.drawPath(path, stroke);
      case 'square':
        canvas.drawRect(
          Rect.fromCenter(center: center, width: half * 1.9, height: half * 1.9),
          stroke,
        );
      case 'dpad' ||
          'dpad_up' ||
          'dpad_right' ||
          'dpad_down' ||
          'dpad_left':
        _paintDpad(canvas, center, side);
    }
  }

  /// Four arms pointing at the middle (up, right, down, left); the lit one
  /// white, the others grey; with none lit ("dpad") all four light.
  void _paintDpad(Canvas canvas, Offset center, double side) {
    const directions = ['dpad_up', 'dpad_right', 'dpad_down', 'dpad_left'];
    final lit = directions.indexOf(glyph);
    final inner = side * 0.1;
    final outer = side * 0.4;
    final width = side * 0.2;
    for (var arm = 0; arm < 4; arm++) {
      final paint = Paint()
        ..color = lit < 0
            ? const Color(0xFFD5D8DC)
            : arm == lit
            ? const Color(0xFFF5F6F7)
            : const Color(0xFF8E9298);
      // The arm drawn pointing up, then turned to its side.
      final path = Path()
        ..moveTo(0, -inner)
        ..lineTo(width / 2, -inner - width / 2)
        ..lineTo(width / 2, -outer)
        ..lineTo(-width / 2, -outer)
        ..lineTo(-width / 2, -inner - width / 2)
        ..close();
      canvas.save();
      canvas.translate(center.dx, center.dy);
      canvas.rotate(arm * math.pi / 2);
      canvas.drawPath(path, paint);
      canvas.restore();
    }
  }

  @override
  bool shouldRepaint(ButtonGlyphPainter oldDelegate) =>
      oldDelegate.glyph != glyph;
}
