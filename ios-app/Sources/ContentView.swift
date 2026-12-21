import SwiftUI

struct ContentView: View {
    @StateObject private var bridge = WatchBridgeManager()

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 16) {
                    // Status Header Card
                    VStack(alignment: .leading, spacing: 8) {
                        HStack {
                            Text("Watch5 iOS Spike Test")
                                .font(.title2.bold())
                                .foregroundColor(.white)
                            Spacer()
                            Text(bridge.isRunning ? "● LIVE" : "TẮT")
                                .font(.caption.bold())
                                .padding(.horizontal, 10)
                                .padding(.vertical, 4)
                                .background(bridge.isRunning ? Color.green.opacity(0.2) : Color.gray.opacity(0.2))
                                .foregroundColor(bridge.isRunning ? .green : .gray)
                                .clipShape(Capsule())
                        }
                        Text(bridge.statusNote)
                            .font(.footnote)
                            .foregroundColor(.secondary)
                    }
                    .padding()
                    .background(Color(red: 0.08, green: 0.11, blue: 0.16))
                    .clipShape(RoundedRectangle(cornerRadius: 18))

                    // Simulated Watch Display Mirror
                    VStack(spacing: 8) {
                        Text("HIỂN THỊ ĐẨY SANG ĐỒNG HỒ")
                            .font(.caption2.bold())
                            .foregroundColor(.cyan)
                        Text(bridge.watchTitle)
                            .font(.system(.headline, design: .monospaced))
                            .foregroundColor(.white)
                            .multilineTextAlignment(.center)
                        Text(bridge.watchArtist)
                            .font(.system(.subheadline, design: .monospaced))
                            .foregroundColor(.cyan)
                            .multilineTextAlignment(.center)
                    }
                    .frame(maxWidth: .infinity)
                    .padding(20)
                    .background(Color.black)
                    .overlay(
                        RoundedRectangle(cornerRadius: 22)
                            .stroke(bridge.isRunning ? Color.green : Color.gray.opacity(0.35), lineWidth: 1.5)
                    )
                    .clipShape(RoundedRectangle(cornerRadius: 22))

                    // 3-Button Live Counters
                    HStack(spacing: 10) {
                        counterTile(label: "⏮ Trái", count: bridge.prevCount, color: .cyan)
                        counterTile(label: "⏯ Giữa", count: bridge.centerCount, color: .green)
                        counterTile(label: "⏭ Phải", count: bridge.nextCount, color: .orange)
                    }

                    // Primary Toggle CTA
                    HStack(spacing: 10) {
                        Button(action: {
                            bridge.isRunning ? bridge.stop() : bridge.start()
                        }) {
                            Text(bridge.isRunning ? "Dừng Now Playing Bridge" : "Bật Now Playing Bridge")
                                .font(.headline)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 14)
                                .background(bridge.isRunning ? Color.red : Color.green)
                                .foregroundColor(bridge.isRunning ? .white : .black)
                                .clipShape(RoundedRectangle(cornerRadius: 14))
                        }

                        Button(action: { bridge.resetCounters() }) {
                            Image(systemName: "arrow.counterclockwise")
                                .font(.headline)
                                .padding(14)
                                .background(Color(red: 0.12, green: 0.16, blue: 0.24))
                                .foregroundColor(.white)
                                .clipShape(RoundedRectangle(cornerRadius: 14))
                        }
                    }

                    // Quick ntfy UTF-8 Test
                    VStack(alignment: .leading, spacing: 10) {
                        Text("Test thông báo ntfy tiếng Việt có dấu")
                            .font(.subheadline.bold())
                        HStack(spacing: 8) {
                            TextField("Nhập ntfy topic (VD: mq-watch5-...)", text: $bridge.ntfyTopic)
                                .textInputAutocapitalization(.never)
                                .autocorrectionDisabled()
                                .padding(10)
                                .background(Color.black.opacity(0.5))
                                .clipShape(RoundedRectangle(cornerRadius: 10))
                            Button("Gửi") {
                                bridge.sendTestNtfy()
                            }
                            .padding(.horizontal, 16)
                            .padding(.vertical, 10)
                            .background(Color.blue)
                            .foregroundColor(.white)
                            .clipShape(RoundedRectangle(cornerRadius: 10))
                        }
                    }
                    .padding()
                    .background(Color(red: 0.08, green: 0.11, blue: 0.16))
                    .clipShape(RoundedRectangle(cornerRadius: 18))

                    // Event Log
                    VStack(alignment: .leading, spacing: 8) {
                        Text("Nhật ký lệnh từ đồng hồ (MPRemoteCommandCenter)")
                            .font(.subheadline.bold())
                        if bridge.logs.isEmpty {
                            Text("Bấm Bật Bridge, sau đó bấm ⏮ / ⏯ / ⏭ trên Redmi Watch 5 Active (thử cả lúc mở lẫn khóa màn hình iPhone) để kiểm chứng.")
                                .font(.caption)
                                .foregroundColor(.secondary)
                        } else {
                            ForEach(bridge.logs.prefix(15), id: \.self) { line in
                                Text(line)
                                    .font(.system(.caption2, design: .monospaced))
                                    .foregroundColor(.cyan)
                                    .frame(maxWidth: .infinity, alignment: .leading)
                            }
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding()
                    .background(Color(red: 0.06, green: 0.08, blue: 0.12))
                    .clipShape(RoundedRectangle(cornerRadius: 18))
                }
                .padding()
            }
            .background(Color(red: 0.02, green: 0.03, blue: 0.05).ignoresSafeArea())
        }
    }

    private func counterTile(label: String, count: Int, color: Color) -> some View {
        VStack(spacing: 4) {
            Text(label)
                .font(.caption)
                .foregroundColor(.secondary)
            Text("\(count)")
                .font(.title.bold())
                .foregroundColor(color)
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 12)
        .background(Color(red: 0.08, green: 0.11, blue: 0.16))
        .clipShape(RoundedRectangle(cornerRadius: 14))
    }
}
