import Darwin
import Foundation

/// Finds the paired PS5 on the local network before a session starts (ConsoleLocator.kt). Routers hand out new
/// addresses, so the one saved at pairing can lead nowhere while the console is on. Android asks the whole network
/// with a broadcast; that needs Apple's multicast entitlement, so here every address of the network is asked by
/// itself, and only when the saved one does not answer at once. "Ağda PS5 ara" at the first pairing asks the same way
/// ([discover]). Blocking: call it off the main thread.
enum ConsoleLocator {
  private static let port: UInt16 = 9302
  private static let resendSeconds = 0.4
  /// The saved address alone is asked this long; a console that did not move costs no scan of the network.
  private static let savedOnlySeconds = 0.3
  private static let question = Array("SRCH * HTTP/1.1\ndevice-discovery-protocol-version:00030010\n".utf8)

  /// The address the console answers from, or nil when it does not answer in time.
  static func find(savedHost: String, mac: Data?, nickname: String, network: [in_addr] = networkAddresses(),
                   timeout: Double = 2) -> String? {
    let descriptor = socket(AF_INET, SOCK_DGRAM, 0)
    guard descriptor >= 0 else { return nil }
    defer { close(descriptor) }
    _ = fcntl(descriptor, F_SETFL, O_NONBLOCK)
    let saved = resolve(savedHost)
    var match = Match(savedHost: saved.map(text) ?? savedHost, mac: mac, nickname: nickname)
    let start = now()
    var nextQuestion = start
    var scanned = false
    while now() - start < timeout {
      let elapsed = now() - start
      if now() >= nextQuestion || (!scanned && elapsed >= savedOnlySeconds) {
        // One address may refuse the question; the others still get it.
        if let saved { ask(descriptor, saved) }
        if elapsed >= savedOnlySeconds {
          scanned = true
          for address in network { ask(descriptor, address) }
        }
        nextQuestion = now() + (scanned ? resendSeconds : savedOnlySeconds)
      }
      var waiting = pollfd(fd: descriptor, events: Int16(POLLIN), revents: 0)
      guard poll(&waiting, 1, 50) > 0 else { continue }
      while let (answer, address) = receive(descriptor) {
        if let found = match.offer(answer, from: address) { return found }
      }
    }
    return match.onlyOneOfThatName
  }

  /// A PS5 on the network, as Android's discovery event describes it.
  struct Found: Equatable {
    let host: String
    let nickname: String
    /// READY, STANDBY or UNKNOWN.
    let state: String

    init?(answer: String, address: String) {
      let fields = ConsoleLocator.fields(answer)
      guard fields["host-type"] == "PS5" else { return nil }
      host = address
      nickname = fields["host-name"] ?? ""
      let status = answer.prefix { !$0.isNewline }.split(separator: " ").dropFirst().first
      state = status == "200" ? "READY" : status == "620" ? "STANDBY" : "UNKNOWN"
    }
  }

  /// Asks every address of the network again and again until [isStopped], and tells [found] every PS5 seen so far
  /// each time that list changes. The addresses are read anew every time: iOS asks the user for the local network
  /// permission at the first question, and only the later ones get through.
  static func discover(isStopped: () -> Bool, found: ([Found]) -> Void) {
    let descriptor = socket(AF_INET, SOCK_DGRAM, 0)
    guard descriptor >= 0 else { return }
    defer { close(descriptor) }
    _ = fcntl(descriptor, F_SETFL, O_NONBLOCK)
    var consoles: [Found] = []
    var nextQuestion = now()
    while !isStopped() {
      if now() >= nextQuestion {
        for address in networkAddresses() { ask(descriptor, address) }
        nextQuestion = now() + 1
      }
      var waiting = pollfd(fd: descriptor, events: Int16(POLLIN), revents: 0)
      guard poll(&waiting, 1, 50) > 0 else { continue }
      while let (answer, address) = receive(descriptor) {
        guard let console = Found(answer: answer, address: address), !consoles.contains(console) else { continue }
        consoles.removeAll { $0.host == address }
        consoles.append(console)
        found(consoles)
      }
    }
  }

  /// Which answer is the paired console: its MAC tells; a pairing without one ([mac] nil) only a [nickname] that a
  /// single PS5 has.
  struct Match {
    let savedHost: String
    let nickname: String
    private let wanted: String?
    private var sameName: Set<String> = []

    init(savedHost: String, mac: Data?, nickname: String) {
      self.savedHost = savedHost
      self.nickname = nickname
      wanted = mac.flatMap { $0.isEmpty ? nil : $0.map { String(format: "%02X", $0) }.joined() }
    }

    mutating func offer(_ answer: String, from address: String) -> String? {
      let fields = ConsoleLocator.fields(answer)
      guard fields["host-type"] == "PS5" else { return nil }
      if let wanted { return fields["host-id"]?.uppercased() == wanted ? address : nil }
      guard !nickname.trimmingCharacters(in: .whitespaces).isEmpty, fields["host-name"] == nickname else { return nil }
      if address == savedHost { return address }
      sameName.insert(address)
      return nil
    }

    var onlyOneOfThatName: String? { sameName.count == 1 ? sameName.first : nil }
  }

  private static func fields(_ answer: String) -> [String: String] {
    var fields: [String: String] = [:]
    for line in answer.split(whereSeparator: \.isNewline).dropFirst() {
      guard let colon = line.firstIndex(of: ":"), colon != line.startIndex else { continue }
      fields[line[..<colon].trimmingCharacters(in: .whitespaces).lowercased()] =
        line[line.index(after: colon)...].trimmingCharacters(in: .whitespaces)
    }
    return fields
  }

  /// Every other address of the networks this device is on (Wi-Fi, cable; not mobile data or a VPN). Of a network
  /// larger than 254 addresses only the part around this device.
  static func networkAddresses() -> [in_addr] {
    var list: UnsafeMutablePointer<ifaddrs>?
    guard getifaddrs(&list) == 0 else { return [] }
    defer { freeifaddrs(list) }
    var found: [in_addr] = []
    var seen: Set<UInt32> = []
    var next = list
    while let entry = next?.pointee {
      next = entry.ifa_next
      let flags = Int32(bitPattern: entry.ifa_flags)
      guard flags & IFF_UP != 0, flags & IFF_BROADCAST != 0, flags & IFF_LOOPBACK == 0,
            let address = entry.ifa_addr, address.pointee.sa_family == UInt8(AF_INET),
            let netmask = entry.ifa_netmask else { continue }
      let own = ipv4(address)
      // 169.254.x.x: a cable without a network.
      guard own >> 16 != 0xA9FE else { continue }
      let mask = ipv4(netmask) | 0xFFFF_FF00
      let first = own & mask
      let last = first | ~mask
      guard last > first + 1 else { continue }
      for host in (first + 1)..<last where host != own && seen.insert(host).inserted {
        found.append(in_addr(s_addr: host.bigEndian))
      }
    }
    return found
  }

  private static func ipv4(_ address: UnsafeMutablePointer<sockaddr>) -> UInt32 {
    address.withMemoryRebound(to: sockaddr_in.self, capacity: 1) { UInt32(bigEndian: $0.pointee.sin_addr.s_addr) }
  }

  private static func now() -> Double { Double(clock_gettime_nsec_np(CLOCK_UPTIME_RAW)) / 1_000_000_000 }

  private static func resolve(_ host: String) -> in_addr? {
    var hints = addrinfo()
    hints.ai_family = AF_INET
    hints.ai_socktype = SOCK_DGRAM
    var result: UnsafeMutablePointer<addrinfo>?
    guard getaddrinfo(host, nil, &hints, &result) == 0, let first = result?.pointee.ai_addr else { return nil }
    defer { freeaddrinfo(result) }
    return first.withMemoryRebound(to: sockaddr_in.self, capacity: 1) { $0.pointee.sin_addr }
  }

  private static func text(_ address: in_addr) -> String {
    var address = address
    var buffer = [CChar](repeating: 0, count: Int(INET_ADDRSTRLEN))
    inet_ntop(AF_INET, &address, &buffer, socklen_t(buffer.count))
    return String(cString: buffer)
  }

  private static func ask(_ descriptor: Int32, _ address: in_addr) {
    var target = sockaddr_in()
    target.sin_len = UInt8(MemoryLayout<sockaddr_in>.size)
    target.sin_family = sa_family_t(AF_INET)
    target.sin_port = port.bigEndian
    target.sin_addr = address
    _ = withUnsafePointer(to: &target) {
      $0.withMemoryRebound(to: sockaddr.self, capacity: 1) {
        sendto(descriptor, question, question.count, 0, $0, socklen_t(MemoryLayout<sockaddr_in>.size))
      }
    }
  }

  private static func receive(_ descriptor: Int32) -> (answer: String, address: String)? {
    var buffer = [UInt8](repeating: 0, count: 2048)
    var from = sockaddr_in()
    var length = socklen_t(MemoryLayout<sockaddr_in>.size)
    let count = withUnsafeMutablePointer(to: &from) {
      $0.withMemoryRebound(to: sockaddr.self, capacity: 1) {
        recvfrom(descriptor, &buffer, buffer.count, 0, $0, &length)
      }
    }
    guard count > 0 else { return nil }
    return (String(decoding: buffer[..<count], as: UTF8.self), text(from.sin_addr))
  }
}
