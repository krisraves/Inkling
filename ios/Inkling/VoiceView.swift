import AVFoundation
import Speech
import SwiftUI

@Observable
final class Recorder {
    var recording = false
    var elapsed: TimeInterval = 0
    var level: Float = 0
    @ObservationIgnored private var rec: AVAudioRecorder?
    @ObservationIgnored private var timer: Timer?

    func start(url: URL) -> Bool {
        let session = AVAudioSession.sharedInstance()
        do {
            try session.setCategory(.playAndRecord, mode: .default, options: [.defaultToSpeaker, .allowBluetooth])
            try session.setActive(true)
            let settings: [String: Any] = [
                AVFormatIDKey: Int(kAudioFormatMPEG4AAC),
                AVSampleRateKey: 44_100,
                AVNumberOfChannelsKey: 1,
                AVEncoderAudioQualityKey: AVAudioQuality.high.rawValue,
            ]
            let r = try AVAudioRecorder(url: url, settings: settings)
            r.isMeteringEnabled = true
            guard r.record() else { return false }
            rec = r
        } catch { return false }
        recording = true
        elapsed = 0
        timer = Timer.scheduledTimer(withTimeInterval: 0.08, repeats: true) { [weak self] _ in
            guard let self, let r = self.rec else { return }
            r.updateMeters()
            self.elapsed = r.currentTime
            self.level = max(0, (r.averagePower(forChannel: 0) + 50) / 50)
        }
        return true
    }

    /// Stops and returns the length in seconds.
    func stop() -> TimeInterval {
        let d = rec?.currentTime ?? elapsed
        rec?.stop()
        rec = nil
        timer?.invalidate()
        timer = nil
        recording = false
        level = 0
        return d
    }
}

@Observable
final class AudioPlayer {
    static let shared = AudioPlayer()
    var playingId: String?
    var progress: Double = 0
    @ObservationIgnored private var player: AVAudioPlayer?
    @ObservationIgnored private var timer: Timer?

    func toggle(id: String, url: URL) {
        if playingId == id { stop(); return }
        stop()
        do {
            let session = AVAudioSession.sharedInstance()
            try? session.setCategory(.playAndRecord, mode: .default, options: [.defaultToSpeaker, .allowBluetooth])
            try? session.setActive(true)
            let p = try AVAudioPlayer(contentsOf: url)
            p.play()
            player = p
            playingId = id
            timer = Timer.scheduledTimer(withTimeInterval: 0.1, repeats: true) { [weak self] _ in
                guard let self, let p = self.player else { return }
                self.progress = p.currentTime / max(p.duration, 0.01)
                if !p.isPlaying { self.stop() }
            }
        } catch {
            stop()
        }
    }

    func stop() {
        player?.stop()
        player = nil
        timer?.invalidate()
        timer = nil
        playingId = nil
        progress = 0
    }
}

/// Transcribes saved memos with the iPhone's built-in speech recognition (on-device when available).
@Observable
final class Transcriber {
    static let shared = Transcriber()
    var busy: Set<String> = []
    @ObservationIgnored private var running: [String: (SFSpeechRecognizer, SFSpeechRecognitionTask)] = [:]

    func run(id: String, url: URL, done: @escaping (String?, String?) -> Void) {
        guard !busy.contains(id) else { return }
        SFSpeechRecognizer.requestAuthorization { status in
            DispatchQueue.main.async {
                guard status == .authorized else {
                    done(nil, "Turn on Speech Recognition for Inkling in Settings to transcribe memos."); return
                }
                guard let rec = SFSpeechRecognizer(locale: Locale.current) ?? SFSpeechRecognizer(), rec.isAvailable else {
                    done(nil, "Speech recognition isn't available right now."); return
                }
                let req = SFSpeechURLRecognitionRequest(url: url)
                req.shouldReportPartialResults = false
                req.addsPunctuation = true
                if rec.supportsOnDeviceRecognition { req.requiresOnDeviceRecognition = true }
                self.busy.insert(id)
                let task = rec.recognitionTask(with: req) { result, error in
                    DispatchQueue.main.async {
                        guard self.busy.contains(id) else { return }
                        if let result, result.isFinal {
                            self.finish(id)
                            done(result.bestTranscription.formattedString, nil)
                        } else if let error {
                            self.finish(id)
                            done(nil, "Couldn't transcribe that memo: \(error.localizedDescription)")
                        }
                    }
                }
                self.running[id] = (rec, task)
            }
        }
    }

    private func finish(_ id: String) {
        busy.remove(id)
        running[id] = nil
    }
}

struct VoiceTab: View {
    @Binding var idea: Idea
    @Environment(Store.self) private var store
    @State private var rec = Recorder()
    @State private var currentId = ""
    @State private var deleting: Memo?
    @State private var message: String?
    private var player: AudioPlayer { AudioPlayer.shared }
    private var tx: Transcriber { Transcriber.shared }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                VStack(spacing: 8) {
                    Button(action: toggle) {
                        ZStack {
                            Circle().fill(Ink.panel)
                            Circle().stroke(rec.recording ? Ink.red : Ink.line, lineWidth: 3)
                            RoundedRectangle(cornerRadius: rec.recording ? 8 : 24)
                                .fill(Ink.red)
                                .frame(width: rec.recording ? 38 : 48, height: rec.recording ? 38 : 48)
                        }
                        .frame(width: 116, height: 116)
                        .scaleEffect(1 + CGFloat(rec.level) * 0.2)
                        .animation(.easeOut(duration: 0.1), value: rec.level)
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(rec.recording ? "Stop recording" : "Record voice memo")
                    Text(duration(rec.elapsed)).font(.system(size: 28, weight: .heavy).monospacedDigit())
                    Text(rec.recording ? "Recording… tap to stop. The transcript appears when you stop." : "Tap to record. Your memo is transcribed when you stop.")
                        .font(.subheadline).foregroundStyle(Ink.muted).multilineTextAlignment(.center)
                }
                .frame(maxWidth: .infinity)
                .padding(.top, 22)

                SectionLabel("Memos")
                if idea.memos.isEmpty { Text("No memos yet.").foregroundStyle(Ink.muted) }
                ForEach($idea.memos) { $memo in
                    MemoCard(memo: $memo, url: store.audioURL(memo.id),
                             onTranscribe: { transcribe(memo.id) },
                             onAddToNotes: {
                                 let t = memo.transcript.trimmingCharacters(in: .whitespacesAndNewlines)
                                 if t.isEmpty { message = "No transcript to add yet."; return }
                                 let n = idea.notes.trimmingCharacters(in: .whitespacesAndNewlines)
                                 idea.notes = n.isEmpty ? t : n + "\n\n" + t
                                 message = "Added to notes."
                             },
                             onDelete: { deleting = memo })
                }
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 30)
        }
        .scrollDismissesKeyboard(.interactively)
        .background(Ink.bg)
        .onDisappear {
            if rec.recording { finish() }   // leaving mid-recording still saves the memo
            player.stop()
        }
        .confirmationDialog("Delete this memo?", isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } }), titleVisibility: .visible) {
            Button("Delete", role: .destructive) {
                if let m = deleting {
                    if player.playingId == m.id { player.stop() }
                    idea.memos.removeAll { $0.id == m.id }
                    try? FileManager.default.removeItem(at: store.audioURL(m.id))
                }
                deleting = nil
            }
        }
        .alert(message ?? "", isPresented: Binding(get: { message != nil }, set: { if !$0 { message = nil } })) {
            Button("OK", role: .cancel) {}
        }
    }

    private func toggle() {
        if rec.recording { finish(); return }
        AVAudioApplication.requestRecordPermission { ok in
            DispatchQueue.main.async {
                guard ok else { message = "Turn on the Microphone for Inkling in Settings."; return }
                player.stop()
                let id = UUID().uuidString
                currentId = id
                if !rec.start(url: store.audioURL(id)) { message = "Couldn't start recording." }
            }
        }
    }

    private func finish() {
        let d = rec.stop()
        let id = currentId
        guard d >= 0.7 else {
            try? FileManager.default.removeItem(at: store.audioURL(id))
            message = "Too short to save."
            return
        }
        idea.memos.insert(Memo(id: id, created: Date(), duration: d), at: 0)
        transcribe(id)
    }

    private func transcribe(_ id: String) {
        let binding = $idea
        tx.run(id: id, url: store.audioURL(id)) { text, err in
            if let text, let i = binding.wrappedValue.memos.firstIndex(where: { $0.id == id }) {
                var n = binding.wrappedValue
                n.memos[i].transcript = n.memos[i].transcript.isEmpty ? text : n.memos[i].transcript + " " + text
                binding.wrappedValue = n
            } else if let err {
                message = err
            }
        }
    }
}

struct MemoCard: View {
    @Binding var memo: Memo
    let url: URL
    let onTranscribe: () -> Void
    let onAddToNotes: () -> Void
    let onDelete: () -> Void
    private var player: AudioPlayer { AudioPlayer.shared }

    var body: some View {
        let playing = player.playingId == memo.id
        let busy = Transcriber.shared.busy.contains(memo.id)
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 12) {
                Button { player.toggle(id: memo.id, url: url) } label: {
                    Image(systemName: playing ? "pause.fill" : "play.fill")
                        .frame(width: 44, height: 44)
                        .background(playing ? Ink.hl : Color(hex: "#26232C"))
                        .foregroundStyle(playing ? Ink.onHl : Ink.text)
                        .clipShape(Circle())
                }
                .accessibilityLabel(playing ? "Pause" : "Play")
                VStack(alignment: .leading, spacing: 8) {
                    HStack {
                        Text(shortDate(memo.created)).font(.footnote).foregroundStyle(Ink.muted)
                        Spacer()
                        Text(duration(memo.duration)).font(.footnote.monospacedDigit()).foregroundStyle(Ink.muted)
                    }
                    ProgressView(value: playing ? player.progress : 0).tint(Ink.hl)
                }
            }
            ZStack(alignment: .topLeading) {
                if memo.transcript.isEmpty {
                    Text(busy ? "Transcribing…" : "Transcript (type, or tap Transcribe)")
                        .foregroundStyle(Color(hex: "#6A6573")).padding(.horizontal, 13).padding(.vertical, 16)
                }
                TextEditor(text: $memo.transcript)
                    .scrollContentBackground(.hidden)
                    .frame(minHeight: 70)
                    .padding(8)
            }
            .background(Ink.bg)
            .clipShape(RoundedRectangle(cornerRadius: 12))
            .overlay(RoundedRectangle(cornerRadius: 12).stroke(Ink.line))
            HStack(spacing: 16) {
                Button(busy ? "Transcribing…" : "Transcribe", action: onTranscribe).disabled(busy)
                Button("Add to notes", action: onAddToNotes).foregroundStyle(Ink.text)
                Spacer()
                Button("Delete", action: onDelete).foregroundStyle(Ink.danger)
            }
            .font(.subheadline.bold())
        }
        .padding(12)
        .background(Ink.panel)
        .clipShape(RoundedRectangle(cornerRadius: 16))
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(Ink.line))
        .padding(.bottom, 12)
    }
}
