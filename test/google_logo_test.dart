import 'package:flutter/material.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:gametranslate/widgets/google_logo.dart';

void main() {
  testWidgets('Google logo paints at the requested size', (tester) async {
    await tester.pumpWidget(
      const Directionality(
        textDirection: TextDirection.ltr,
        child: Center(child: GoogleLogo(size: 24)),
      ),
    );
    expect(tester.takeException(), isNull);
    expect(tester.getSize(find.byType(GoogleLogo)), const Size(24, 24));
  });
}
