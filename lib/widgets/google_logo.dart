import 'package:flutter/widgets.dart';

/// Google's standard four-colour "G" mark, drawn from its official 48×48 SVG
/// paths so sign-in buttons follow Google's branding without an image asset.
class GoogleLogo extends StatelessWidget {
  const GoogleLogo({super.key, this.size = 18});

  final double size;

  @override
  Widget build(BuildContext context) => SizedBox.square(
    dimension: size,
    child: const CustomPaint(painter: _GoogleLogoPainter()),
  );
}

class _GoogleLogoPainter extends CustomPainter {
  const _GoogleLogoPainter();

  static const _parts = <(int, String)>[
    (
      0xFFEA4335,
      'M24 9.5c3.54 0 6.71 1.22 9.21 3.6l6.85-6.85C35.9 2.38 30.47 0 24 0 '
          '14.62 0 6.51 5.38 2.56 13.22l7.98 6.19C12.43 13.72 17.74 9.5 24 9.5z',
    ),
    (
      0xFF4285F4,
      'M46.98 24.55c0-1.57-.15-3.09-.38-4.55H24v9.02h12.94c-.58 2.96-2.26 '
          '5.48-4.78 7.18l7.73 6c4.51-4.18 7.09-10.36 7.09-17.65z',
    ),
    (
      0xFFFBBC05,
      'M10.53 28.59c-.48-1.45-.76-2.99-.76-4.59s.27-3.14.76-4.59l-7.98-6.19'
          'C.92 16.46 0 20.12 0 24c0 3.88.92 7.54 2.56 10.78l7.97-6.19z',
    ),
    (
      0xFF34A853,
      'M24 48c6.48 0 11.93-2.13 15.89-5.81l-7.73-6c-2.15 1.45-4.92 2.3-8.16 '
          '2.3-6.26 0-11.57-4.22-13.47-9.91l-7.98 6.19C6.51 42.62 14.62 48 24 48z',
    ),
  ];

  static final _paths = [
    for (final (color, data) in _parts) (Color(color), _parse(data)),
  ];

  @override
  void paint(Canvas canvas, Size size) {
    canvas.scale(size.width / 48, size.height / 48);
    for (final (color, path) in _paths) {
      canvas.drawPath(path, Paint()..color = color);
    }
  }

  @override
  bool shouldRepaint(_GoogleLogoPainter oldDelegate) => false;

  /// Parses the SVG path commands these four paths use (M, L, H, V, C, S, Z,
  /// absolute and relative).
  static Path _parse(String data) {
    final path = Path();
    final tokens = RegExp(
      r'[MLHVCSZmlhvcsz]|-?(?:\d+\.?\d*|\.\d+)',
    ).allMatches(data).map((m) => m[0]!).toList();
    var index = 0;
    var command = '';
    var x = 0.0, y = 0.0;
    var controlX = 0.0, controlY = 0.0;
    double next() => double.parse(tokens[index++]);
    while (index < tokens.length) {
      if (RegExp(r'[A-Za-z]').hasMatch(tokens[index])) {
        command = tokens[index++];
      }
      final relative = command == command.toLowerCase();
      final dx = relative ? x : 0.0, dy = relative ? y : 0.0;
      switch (command.toUpperCase()) {
        case 'M':
          x = next() + dx;
          y = next() + dy;
          path.moveTo(x, y);
          command = relative ? 'l' : 'L';
        case 'L':
          x = next() + dx;
          y = next() + dy;
          path.lineTo(x, y);
        case 'H':
          x = next() + dx;
          path.lineTo(x, y);
        case 'V':
          y = next() + dy;
          path.lineTo(x, y);
        case 'C':
          final x1 = next() + dx, y1 = next() + dy;
          controlX = next() + dx;
          controlY = next() + dy;
          x = next() + dx;
          y = next() + dy;
          path.cubicTo(x1, y1, controlX, controlY, x, y);
        case 'S':
          final x1 = 2 * x - controlX, y1 = 2 * y - controlY;
          controlX = next() + dx;
          controlY = next() + dy;
          x = next() + dx;
          y = next() + dy;
          path.cubicTo(x1, y1, controlX, controlY, x, y);
        case 'Z':
          path.close();
      }
      if (!'CcSs'.contains(command)) {
        controlX = x;
        controlY = y;
      }
    }
    return path;
  }
}
