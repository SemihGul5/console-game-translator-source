import 'samsung_tv_install.dart';

/// The Samsung TV that is set up. Its app connects from [host] without a code;
/// the rest is for opening the app from the phone.
class SamsungPairedTv {
  SamsungPairedTv(
    this.host, {
    this.id = '',
    this.mac = '',
    this.sdb = false,
    this.installed = false,
    this.token,
    this.fingerprint,
  });

  String host;

  /// Who the TV says it is, to follow it to a new address.
  String id;
  String mac;

  /// The developer connection has opened the app on this TV.
  bool sdb;

  /// The app has connected since it was last opened without the TV's list of
  /// apps confirming that it is there.
  bool installed;

  /// The permission of the remote-control connection and the certificate it
  /// belongs to.
  String? token;
  String? fingerprint;

  /// Misses of the developer connection in a row, for SamsungRemoteRule.
  int waits = 0;

  /// The user refused the TV's question, or nobody answered it: not asked
  /// again until the user wants the app opened.
  bool refused = false;

  Map<String, Object?> toJson() => {
    'kind': 'samsung',
    'host': host,
    'id': id,
    'mac': mac,
    'sdb': sdb,
    'installed': installed,
    'token': token,
    'fingerprint': fingerprint,
  };

  /// Null for the records of older builds, which named only the brand.
  static SamsungPairedTv? fromJson(Map<dynamic, dynamic> record) {
    final host = record['host'];
    if (host is! String || host.isEmpty) return null;
    String text(String key) => record[key] is String ? record[key] : '';
    return SamsungPairedTv(
      host,
      id: text('id'),
      mac: text('mac'),
      sdb: record['sdb'] == true,
      installed: record['installed'] == true,
      token: record['token'] is String ? record['token'] as String : null,
      fingerprint: record['fingerprint'] is String
          ? record['fingerprint'] as String
          : null,
    );
  }
}

/// Whether [host], from where our TV app asked for this phone, is [tv] with a
/// new address: it says so itself, or it is the only Samsung TV around while
/// the old address no longer answers. The order of the checks is CouchSubs'
/// SamsungTvFollow (556cb4d).
Future<bool> isSamsungTvMovedTo(SamsungPairedTv tv, String host) async {
  final asking = await SamsungTvInstall.info(host);
  if (asking == null) return false;
  final old = await SamsungTvInstall.info(tv.host);
  if (old != null && old.isTv(tv.id, tv.mac) != false) return false;
  final same = asking.isTv(tv.id, tv.mac);
  if (same != null) return same;
  final others = (await SamsungTvInstall.findTvs()).where(
    (info) => info.host != tv.host,
  );
  return others.length == 1 && others.single.host == host;
}
