import Foundation
import AVFoundation
import MediaPlayer
import UIKit

final class WatchBridgeManager: ObservableObject {
    @Published var isRunning: Bool = false
    @Published var prevCount: Int = 0
    @Published var centerCount: Int = 0
    @Published var nextCount: Int = 0
    @Published var watchTitle: String = "Watch5 iOS Spike Test"
    @Published var watchArtist: String = "<<Prev | ||Center | >>Next"
    @Published var statusNote: String = "Chưa chạy. Bấm Bật để chiếm Now Playing trên iPhone."
    @Published var ntfyTopic: String = UserDefaults.standard.string(forKey: "ntfy_topic") ?? ""
    @Published var logs: [String] = []

    private var player: AVAudioPlayer?
    private var centerTapTimes: [Date] = []
    private var syncNonce: Int = 0
    private var interruptionObserver: NSObjectProtocol?

    init() {
        interruptionObserver = NotificationCenter.default.addObserver(
            forName: AVAudioSession.interruptionNotification,
            object: AVAudioSession.sharedInstance(),
            queue: .main
        ) { [weak self] note in
            self?.handleInterruption(note)
        }
    }

    deinit {
        if let obs = interruptionObserver {
            NotificationCenter.default.removeObserver(obs)
        }
    }

    func log(_ msg: String) {
        let df = DateFormatter()
        df.dateFormat = "HH:mm:ss"
        let line = "[\(df.string(from: Date()))] \(msg)"
        DispatchQueue.main.async {
            self.logs.insert(line, at: 0)
            if self.logs.count > 40 { self.logs.removeLast() }
        }
    }

    func start() {
        guard !isRunning else { return }
        do {
            // IMPORTANT: Never use .mixWithOthers, otherwise iOS refuses to grant Now Playing / MPRemoteCommandCenter!
            let session = AVAudioSession.sharedInstance()
            try session.setCategory(.playback, mode: .default, options: [])
            try session.setActive(true)

            let wav = makeSilentWav(durationSec: 4, sampleRate: 8000)
            let audioPlayer = try AVAudioPlayer(data: wav)
            audioPlayer.numberOfLoops = -1
            audioPlayer.volume = 0.005
            audioPlayer.prepareToPlay()
            audioPlayer.play()
            self.player = audioPlayer

            registerRemoteCommands()
            UIApplication.shared.beginReceivingRemoteControlEvents()

            isRunning = true
            statusNote = "Đang chiếm Now Playing! Mở màn hình Nhạc trên Redmi Watch 5 Active và bấm thử 3 nút."
            pushNowPlaying(title: "TEST iOS OK [0/0/0]", artist: "<<Prev ||Center >>Next")
            log("Đã khởi chạy Audio Session + MPNowPlayingInfoCenter")
        } catch {
            statusNote = "Lỗi bật Audio Session: \(error.localizedDescription)"
            log("LỖI start(): \(error.localizedDescription)")
        }
    }

    func stop() {
        player?.stop()
        player = nil
        clearRemoteCommands()
        UIApplication.shared.endReceivingRemoteControlEvents()
        MPNowPlayingInfoCenter.default().nowPlayingInfo = nil
        try? AVAudioSession.sharedInstance().setActive(false, options: .notifyOthersOnDeactivation)
        isRunning = false
        statusNote = "Đã tắt. Spotify / Apple Music có thể dùng Now Playing bình thường."
        log("Đã dừng Watch5 iOS Bridge")
    }

    func resetCounters() {
        prevCount = 0
        centerCount = 0
        nextCount = 0
        if isRunning {
            pushNowPlaying(title: "TEST iOS OK [0/0/0]", artist: "<<Prev ||Center >>Next")
        }
        log("Đã đặt lại bộ đếm nút")
    }

    func sendTestNtfy() {
        let topic = ntfyTopic.trimmingCharacters(in: .whitespacesAndNewlines)
        UserDefaults.standard.set(topic, forKey: "ntfy_topic")
        guard !topic.isEmpty else {
            log("Chưa nhập ntfy topic!")
            return
        }
        guard let url = URL(string: "https://ntfy.sh") else { return }
        var req = URLRequest(url: url)
        req.httpMethod = "POST"
        req.setValue("application/json; charset=utf-8", forHTTPHeaderField: "Content-Type")
        let payload: [String: Any] = [
            "topic": topic,
            "title": "Watch5 iOS Test ✅",
            "message": "Thông báo tiếng Việt có dấu từ iPhone qua ntfy → Mi Fitness → Redmi Watch 5 Active! (Đếm: ⏮\(prevCount) ⏯\(centerCount) ⏭\(nextCount))",
            "priority": 4,
            "tags": ["white_check_mark"]
        ]
        req.httpBody = try? JSONSerialization.data(withJSONObject: payload)
        log("Đang gửi ntfy tới topic '\(topic)'...")
        URLSession.shared.dataTask(with: req) { _, resp, err in
            if let err = err {
                self.log("Lỗi gửi ntfy: \(err.localizedDescription)")
            } else if let http = resp as? HTTPURLResponse {
                self.log("ntfy phản hồi HTTP \(http.statusCode)")
            }
        }.resume()
    }

    private func registerRemoteCommands() {
        let cc = MPRemoteCommandCenter.shared()
        clearRemoteCommands()

        cc.previousTrackCommand.isEnabled = true
        cc.previousTrackCommand.addTarget { [weak self] _ in
            self?.onWatchButton("prev", raw: "previousTrack")
            return .success
        }

        cc.nextTrackCommand.isEnabled = true
        cc.nextTrackCommand.addTarget { [weak self] _ in
            self?.onWatchButton("next", raw: "nextTrack")
            return .success
        }

        cc.togglePlayPauseCommand.isEnabled = true
        cc.togglePlayPauseCommand.addTarget { [weak self] _ in
            self?.onWatchButton("center", raw: "togglePlayPause")
            self?.pulsePlaybackRate()
            return .success
        }

        cc.pauseCommand.isEnabled = true
        cc.pauseCommand.addTarget { [weak self] _ in
            self?.onWatchButton("center", raw: "pause")
            self?.pulsePlaybackRate()
            return .success
        }

        cc.playCommand.isEnabled = true
        cc.playCommand.addTarget { [weak self] _ in
            self?.onWatchButton("center", raw: "play")
            self?.pulsePlaybackRate()
            return .success
        }
    }

    private func clearRemoteCommands() {
        let cc = MPRemoteCommandCenter.shared()
        cc.previousTrackCommand.removeTarget(nil)
        cc.nextTrackCommand.removeTarget(nil)
        cc.togglePlayPauseCommand.removeTarget(nil)
        cc.pauseCommand.removeTarget(nil)
        cc.playCommand.removeTarget(nil)
    }

    private func onWatchButton(_ kind: String, raw: String) {
        DispatchQueue.main.async {
            let now = Date()
            switch kind {
            case "prev":
                self.prevCount += 1
                self.centerTapTimes.removeAll()
            case "next":
                self.nextCount += 1
                self.centerTapTimes.removeAll()
            default:
                self.centerCount += 1
                self.centerTapTimes.append(now)
                self.centerTapTimes.removeAll { now.timeIntervalSince($0) > 2.8 }
                if self.centerTapTimes.count >= 4 {
                    self.centerTapTimes.removeAll()
                    self.log("COMBO 4x CENTER PHÁT HIỆN! (Mở Mini-OS Menu)")
                }
            }

            let t = "NUT \(kind.uppercased())! [\(self.prevCount)/\(self.centerCount)/\(self.nextCount)]"
            let a = "Event: \(raw) • Lock/Unlock OK"
            self.pushNowPlaying(title: t, artist: a)
            self.log("NHẬN LỆNH TỪ ĐỒNG HỒ: \(kind.uppercased()) (\(raw))")
        }
    }

    private func pulsePlaybackRate() {
        // Brief 0.0 -> 1.0 rate pulse keeps Watch / iOS playback state synced so center button always fires
        DispatchQueue.main.async {
            var info = MPNowPlayingInfoCenter.default().nowPlayingInfo ?? [:]
            info[MPNowPlayingInfoPropertyPlaybackRate] = 0.0
            MPNowPlayingInfoCenter.default().nowPlayingInfo = info
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.18) { [weak self] in
                guard let self = self, self.isRunning else { return }
                if self.player?.isPlaying == false { self.player?.play() }
                var live = MPNowPlayingInfoCenter.default().nowPlayingInfo ?? [:]
                live[MPNowPlayingInfoPropertyPlaybackRate] = 1.0
                MPNowPlayingInfoCenter.default().nowPlayingInfo = live
            }
        }
    }

    private func pushNowPlaying(title: String, artist: String) {
        syncNonce = (syncNonce + 1) % 2
        let nudgedArtist = syncNonce == 1 ? "\(artist) " : artist
        watchTitle = title
        watchArtist = artist
        MPNowPlayingInfoCenter.default().nowPlayingInfo = [
            MPMediaItemPropertyTitle: title,
            MPMediaItemPropertyArtist: nudgedArtist,
            MPMediaItemPropertyAlbumTitle: "Watch5 iOS Test",
            MPMediaItemPropertyPlaybackDuration: 60.0,
            MPNowPlayingInfoPropertyElapsedPlaybackTime: 1.0,
            MPNowPlayingInfoPropertyPlaybackRate: 1.0
        ]
    }

    private func handleInterruption(_ note: Notification) {
        guard let info = note.userInfo,
              let raw = info[AVAudioSessionInterruptionTypeKey] as? UInt,
              let type = AVAudioSession.InterruptionType(rawValue: raw) else { return }
        if type == .began {
            statusNote = "Mất quyền Now Playing (app nhạc/cuộc gọi khác chiếm audio)."
            log("AVAudioSession Interruption BEGAN (app khác chiếm Now Playing)")
        } else if type == .ended {
            log("AVAudioSession Interruption ENDED")
            if isRunning {
                try? AVAudioSession.sharedInstance().setActive(true)
                player?.play()
                pushNowPlaying(title: watchTitle, artist: watchArtist)
                statusNote = "Đã lấy lại Now Playing sau gián đoạn."
            }
        }
    }

    // Generates a tiny 16-bit mono 8kHz PCM WAV with +/-1 LSB inaudible dither
    private func makeSilentWav(durationSec: Int, sampleRate: Int) -> Data {
        let numSamples = durationSec * sampleRate
        let dataSize = numSamples * 2
        var d = Data()
        func appendU32(_ v: UInt32) { var le = v.littleEndian; d.append(Data(bytes: &le, count: 4)) }
        func appendU16(_ v: UInt16) { var le = v.littleEndian; d.append(Data(bytes: &le, count: 2)) }

        d.append(contentsOf: "RIFF".utf8)
        appendU32(UInt32(36 + dataSize))
        d.append(contentsOf: "WAVE".utf8)
        d.append(contentsOf: "fmt ".utf8)
        appendU32(16)
        appendU16(1) // PCM
        appendU16(1) // mono
        appendU32(UInt32(sampleRate))
        appendU32(UInt32(sampleRate * 2))
        appendU16(2)
        appendU16(16)
        d.append(contentsOf: "data".utf8)
        appendU32(UInt32(dataSize))
        for i in 0..<numSamples {
            var s: Int16 = (i % 2 == 0) ? 1 : -1
            d.append(Data(bytes: &s, count: 2))
        }
        return d
    }
}
