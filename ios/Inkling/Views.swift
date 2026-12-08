import AVFoundation
import PhotosUI
import Speech
import SwiftUI
import UIKit

@main
struct InklingApp: App {
    @State private var store = Store()
    var body: some Scene {
        WindowGroup {
            HomeView()
                .environment(store)
                .preferredColorScheme(.dark)
                .tint(Ink.hl)
        }
    }
}

// MARK: - Home

struct HomeView: View {
    @Environment(Store.self) private var store
    @State private var path: [String] = []
    @State private var query = ""
    @State private var filter = "All"
    @State private var settings = false

    private var used: [String] { ["All"] + MEDIA.filter { m in store.ideas.contains { $0.medium == m } } }

    private var list: [Idea] {
        let q = query.trimmingCharacters(in: .whitespaces).lowercased()
        return store.ideas
            .filter { filter == "All" || $0.medium == filter }
            .filter { q.isEmpty || $0.searchText.contains(q) }
            .sorted { $0.updated > $1.updated }
    }

    var body: some View {
        NavigationStack(path: $path) {
            ZStack(alignment: .bottom) {
                Ink.bg.ignoresSafeArea()
                ScrollView {
                    VStack(alignment: .leading, spacing: 12) {
                        if used.count > 1 {
                            ScrollView(.horizontal, showsIndicators: false) {
                                HStack(spacing: 8) {
                                    ForEach(used, id: \.self) { m in Chip(text: m, on: filter == m) { filter = m } }
                                }
                            }
                        }
                        if store.ideas.isEmpty {
                            empty("Your idea jar is empty", "Tap New idea to sketch, jot, or talk one out.")
                        } else if list.isEmpty {
                            empty("Nothing matches", "Try a different word or filter.")
                        } else {
                            LazyVGrid(columns: [GridItem(.adaptive(minimum: 150), spacing: 12)], spacing: 12) {
                                ForEach(list) { idea in
                                    Button { path.append(idea.id) } label: { IdeaCard(idea: idea) }.buttonStyle(.plain)
                                }
                            }
                        }
                    }
                    .padding(.horizontal, 16)
                    .padding(.bottom, 110)
                }
                Button {
                    let i = store.create()
                    path.append(i.id)
                } label: {
                    Label("New idea", systemImage: "plus")
                        .font(.system(size: 17, weight: .heavy))
                        .padding(.horizontal, 26).frame(height: 58)
                        .background(Ink.hl).foregroundStyle(Ink.onHl)
                        .clipShape(Capsule())
                        .shadow(color: .black.opacity(0.5), radius: 14, y: 8)
                }
                .padding(.bottom, 16)
            }
            .navigationTitle("Inkling")
            .searchable(text: $query, prompt: "Search ideas, notes, memos")
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    Button { settings = true } label: { Image(systemName: "gearshape") }.accessibilityLabel("Backup and info")
                }
            }
            .navigationDestination(for: String.self) { id in EditorView(id: id) }
            .sheet(isPresented: $settings) { SettingsView() }
            .onChange(of: used) { if !used.contains(filter) { filter = "All" } }
        }
    }

    private func empty(_ title: String, _ body: String) -> some View {
        VStack(spacing: 6) {
            Text(title).font(.title3.bold())
            Text(body).foregroundStyle(Ink.muted).multilineTextAlignment(.center)
        }
        .frame(maxWidth: .infinity).padding(.top, 70)
    }
}

struct IdeaCard: View {
    let idea: Idea
    @Environment(Store.self) private var store

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Color(hex: "#111014")
                .aspectRatio(0.75, contentMode: .fit)
                .overlay {
                    if idea.hasSketch {
                        ThumbImage(url: store.thumbURL(idea.id), version: store.thumbVersion)
                    } else {
                        VStack(alignment: .leading, spacing: 0) {
                            if !idea.palette.isEmpty {
                                HStack(spacing: 0) { ForEach(idea.palette) { Color(hex: $0.hex) } }.frame(height: 70)
                            }
                            Text(preview).font(.footnote).foregroundStyle(Ink.muted).lineLimit(7).padding(12)
                            Spacer(minLength: 0)
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                    }
                }
                .clipped()
            VStack(alignment: .leading, spacing: 4) {
                Text(idea.title.isEmpty ? "Untitled idea" : idea.title).font(.subheadline.bold()).lineLimit(1)
                HStack(spacing: 0) {
                    Text(shortDate(idea.updated) + (idea.memos.isEmpty ? "" : " · \(idea.memos.count) memo\(idea.memos.count == 1 ? "" : "s")"))
                        .font(.caption).foregroundStyle(Ink.muted).lineLimit(1)
                    Spacer(minLength: 4)
                    HStack(spacing: -3) {
                        ForEach(idea.palette.prefix(5)) { s in
                            Circle().fill(Color(hex: s.hex)).frame(width: 12, height: 12).overlay(Circle().stroke(Ink.panel, lineWidth: 1.5))
                        }
                    }
                }
            }
            .padding(12)
        }
        .background(Ink.panel)
        .clipShape(RoundedRectangle(cornerRadius: 18))
        .overlay(RoundedRectangle(cornerRadius: 18).stroke(Ink.line))
    }

    private var preview: String {
        let t = idea.notes.isEmpty ? (idea.memos.first?.transcript ?? "") : idea.notes
        return t.isEmpty ? "Empty idea" : t
    }
}

struct ThumbImage: View {
    let url: URL
    let version: Int
    @State private var img: UIImage?
    var body: some View {
        Group {
            if let img { Image(uiImage: img).resizable().scaledToFill() } else { Color.clear }
        }
        .task(id: version) { img = UIImage(contentsOfFile: url.path) }
    }
}

// MARK: - Editor

struct EditorView: View {
    let id: String
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    @StateObject private var sketch = SketchModel()
    @State private var tab = 0
    @State private var confirmDelete = false
    @State private var share: ShareItem?
    @State private var deleted = false
    @State private var loaded = false

    private var idea: Binding<Idea> {
        Binding(
            get: { store.ideas.first { $0.id == id } ?? Idea() },
            set: { store.update($0) }
        )
    }

    var body: some View {
        TabView(selection: $tab) {
            SketchTab(idea: idea, model: sketch)
                .tabItem { Label("Sketch", systemImage: "pencil.tip") }.tag(0)
            NotesTab(idea: idea)
                .tabItem { Label("Notes", systemImage: "text.alignleft") }.tag(1)
            VoiceTab(idea: idea)
                .tabItem { Label("Voice", systemImage: "mic") }.tag(2)
                .badge(idea.wrappedValue.memos.count)
            ColorsTab(idea: idea)
                .tabItem { Label("Colors", systemImage: "paintpalette") }.tag(3)
        }
        .background(Ink.bg)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .principal) {
                TextField("Untitled idea", text: idea.title)
                    .font(.headline.weight(.heavy))
                    .multilineTextAlignment(.center)
                    .submitLabel(.done)
            }
            ToolbarItem(placement: .topBarTrailing) {
                Menu {
                    Button {
                        let img = Render.image(sketch.strokes, background: idea.wrappedValue.background, scale: 1)
                        share = ShareItem(items: [img])
                    } label: { Label("Share or save sketch", systemImage: "square.and.arrow.up") }
                    Button {
                        store.update(idea.wrappedValue)
                        _ = store.duplicate(idea.wrappedValue, drawing: sketch.strokes)
                        dismiss()
                    } label: { Label("Duplicate idea", systemImage: "plus.square.on.square") }
                    Button(role: .destructive) { confirmDelete = true } label: { Label("Delete idea", systemImage: "trash") }
                } label: { Image(systemName: "ellipsis.circle") }
            }
        }
        .confirmationDialog("Delete this idea?", isPresented: $confirmDelete, titleVisibility: .visible) {
            Button("Delete", role: .destructive) {
                deleted = true
                AudioPlayer.shared.stop()
                store.delete(id)
                dismiss()
            }
        } message: { Text("The sketch, notes, photos and voice memos will be removed for good.") }
        .sheet(item: $share) { ActivityView(items: $0.items) }
        .onAppear {
            guard !loaded else { return }
            loaded = true
            let i = idea.wrappedValue
            sketch.load(store.loadDrawing(id))
            sketch.color = UIColor(hex: i.background).isLight ? "#111111" : "#FFFFFF"
            tab = (i.hasSketch || i.notes.isEmpty) ? 0 : 1
            sketch.onChange = { strokes in
                store.saveDrawing(id, strokes)
                var n = idea.wrappedValue
                n.hasSketch = !(strokes.isEmpty || strokes.last?.clear == true)
                idea.wrappedValue = n
            }
        }
        .onDisappear {
            guard !deleted, store.index(id) != nil else { return }
            AudioPlayer.shared.stop()
            let i = idea.wrappedValue
            if i.isBlank && sketch.strokes.isEmpty {
                store.delete(id)
            } else {
                store.saveDrawing(id, sketch.strokes, now: true)
                store.saveNow(id)
                store.writeThumb(i, drawing: sketch.strokes)
            }
        }
    }
}

// MARK: - Notes

@Observable
final class Dictation {
    var listening = false
    @ObservationIgnored private let engine = AVAudioEngine()
    @ObservationIgnored private var request: SFSpeechAudioBufferRecognitionRequest?
    @ObservationIgnored private var task: SFSpeechRecognitionTask?
    @ObservationIgnored private var recognizer: SFSpeechRecognizer?

    func start(onText: @escaping (String) -> Void, onFail: @escaping (String) -> Void) {
        SFSpeechRecognizer.requestAuthorization { status in
            DispatchQueue.main.async {
                guard status == .authorized else { onFail("Turn on Speech Recognition for Inkling in Settings."); return }
                AVAudioApplication.requestRecordPermission { ok in
                    DispatchQueue.main.async {
                        guard ok else { onFail("Turn on the Microphone for Inkling in Settings."); return }
                        self.begin(onText: onText, onFail: onFail)
                    }
                }
            }
        }
    }

    private func begin(onText: @escaping (String) -> Void, onFail: @escaping (String) -> Void) {
        guard let rec = SFSpeechRecognizer(locale: Locale.current) ?? SFSpeechRecognizer(), rec.isAvailable else {
            onFail("Speech recognition isn't available right now. Try the mic on your keyboard."); return
        }
        let session = AVAudioSession.sharedInstance()
        try? session.setCategory(.playAndRecord, mode: .measurement, options: [.duckOthers, .defaultToSpeaker])
        try? session.setActive(true, options: .notifyOthersOnDeactivation)
        let req = SFSpeechAudioBufferRecognitionRequest()
        req.shouldReportPartialResults = true
        req.addsPunctuation = true
        if rec.supportsOnDeviceRecognition { req.requiresOnDeviceRecognition = true }
        let input = engine.inputNode
        input.removeTap(onBus: 0)
        input.installTap(onBus: 0, bufferSize: 1024, format: input.outputFormat(forBus: 0)) { buf, _ in req.append(buf) }
        engine.prepare()
        do { try engine.start() } catch { onFail("Couldn't start the microphone."); return }
        request = req
        recognizer = rec
        listening = true
        task = rec.recognitionTask(with: req) { [weak self] result, error in
            DispatchQueue.main.async {
                if let result { onText(result.bestTranscription.formattedString) }
                if error != nil || result?.isFinal == true { self?.stop() }
            }
        }
    }

    func stop() {
        guard listening else { return }
        listening = false
        engine.stop()
        engine.inputNode.removeTap(onBus: 0)
        request?.endAudio()
        task?.finish()
        request = nil
        task = nil
    }
}

struct NotesTab: View {
    @Binding var idea: Idea
    @Environment(Store.self) private var store
    @State private var dict = Dictation()
    @State private var newItem = ""
    @State private var picks: [PhotosPickerItem] = []
    @State private var viewing: IDBox?
    @State private var message: String?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 6) {
                SectionLabel("Medium")
                Flow {
                    ForEach(MEDIA, id: \.self) { m in
                        Chip(text: m, on: idea.medium == m) { idea.medium = idea.medium == m ? "" : m }
                    }
                }
                SectionLabel("The idea")
                ZStack(alignment: .topLeading) {
                    if idea.notes.isEmpty {
                        Text("What's the piece? Mood, light, composition, what it's about…")
                            .foregroundStyle(Color(hex: "#6A6573")).padding(.horizontal, 13).padding(.vertical, 16)
                    }
                    TextEditor(text: $idea.notes)
                        .scrollContentBackground(.hidden)
                        .frame(minHeight: 160)
                        .padding(8)
                }
                .background(Ink.panel)
                .clipShape(RoundedRectangle(cornerRadius: 14))
                .overlay(RoundedRectangle(cornerRadius: 14).stroke(Ink.line))

                HStack(spacing: 12) {
                    Button {
                        if dict.listening { dict.stop() } else { startDictation() }
                    } label: {
                        Label(dict.listening ? "Stop" : "Dictate", systemImage: dict.listening ? "stop.fill" : "mic.fill")
                            .font(.subheadline.bold()).padding(.horizontal, 16).frame(height: 44)
                            .background(dict.listening ? Ink.red : Ink.panel).foregroundStyle(dict.listening ? .white : Ink.text)
                            .clipShape(RoundedRectangle(cornerRadius: 12))
                    }
                    if dict.listening { Text("Listening…").foregroundStyle(Ink.red) }
                }
                .padding(.top, 4)
                Text("Speak and your words are typed into the note. Your keyboard's mic works too.")
                    .font(.footnote).foregroundStyle(Ink.muted)

                SectionLabel("Checklist")
                ForEach($idea.checklist) { $item in
                    HStack(spacing: 12) {
                        Button { item.done.toggle() } label: {
                            Image(systemName: item.done ? "checkmark.circle.fill" : "circle")
                                .font(.system(size: 24)).foregroundStyle(item.done ? Ink.hl : Color(hex: "#5D5866"))
                        }
                        TextField("Item", text: $item.text)
                            .strikethrough(item.done).foregroundStyle(item.done ? Ink.muted : Ink.text)
                        Button { idea.checklist.removeAll { $0.id == item.id } } label: {
                            Image(systemName: "xmark").foregroundStyle(Ink.muted).frame(width: 36, height: 36)
                        }
                        .accessibilityLabel("Remove item")
                    }
                    .padding(.vertical, 4)
                    Divider().overlay(Ink.line)
                }
                HStack {
                    TextField("Add an item", text: $newItem)
                        .submitLabel(.done).onSubmit(addItem)
                        .padding(.horizontal, 14).frame(height: 48)
                        .background(Ink.panel).clipShape(RoundedRectangle(cornerRadius: 14))
                        .overlay(RoundedRectangle(cornerRadius: 14).stroke(Ink.line))
                    Button("Add", action: addItem).bold().padding(.horizontal, 16).frame(height: 48)
                        .background(Ink.panel).clipShape(RoundedRectangle(cornerRadius: 12))
                }
                .padding(.top, 4)

                SectionLabel("Reference photos")
                LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 8), count: 3), spacing: 8) {
                    ForEach(idea.photos, id: \.self) { name in
                        Ink.panel.aspectRatio(1, contentMode: .fit)
                            .overlay {
                                if let img = UIImage(contentsOfFile: store.photoURL(name).path) {
                                    Image(uiImage: img).resizable().scaledToFill()
                                }
                            }
                            .clipShape(RoundedRectangle(cornerRadius: 12))
                            .overlay(alignment: .topTrailing) {
                                Button {
                                    idea.photos.removeAll { $0 == name }
                                    try? FileManager.default.removeItem(at: store.photoURL(name))
                                } label: {
                                    Image(systemName: "xmark").font(.caption.bold()).foregroundStyle(.white)
                                        .frame(width: 28, height: 28).background(.black.opacity(0.6)).clipShape(Circle())
                                }
                                .padding(4)
                            }
                            .onTapGesture { viewing = IDBox(id: name) }
                    }
                    PhotosPicker(selection: $picks, maxSelectionCount: 8, matching: .images) {
                        VStack(spacing: 4) {
                            Image(systemName: "photo.badge.plus").font(.title2)
                            Text("Add photo").font(.footnote)
                        }
                        .foregroundStyle(Ink.muted)
                        .frame(maxWidth: .infinity).aspectRatio(1, contentMode: .fit)
                        .overlay(RoundedRectangle(cornerRadius: 12).strokeBorder(Color(hex: "#4A4652"), style: StrokeStyle(lineWidth: 1.5, dash: [5])))
                    }
                }
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 30)
        }
        .scrollDismissesKeyboard(.interactively)
        .background(Ink.bg)
        .onDisappear { dict.stop() }
        .onChange(of: picks) {
            guard !picks.isEmpty else { return }
            let items = picks
            picks = []
            Task {
                var added: [String] = []
                for item in items {
                    if let data = try? await item.loadTransferable(type: Data.self), let name = store.importPhoto(data) { added.append(name) }
                }
                idea.photos.append(contentsOf: added)
                if added.count < items.count { message = "Some photos couldn't be added." }
            }
        }
        .sheet(item: $viewing) { box in
            ZStack {
                Color.black.ignoresSafeArea()
                if let img = UIImage(contentsOfFile: store.photoURL(box.id).path) {
                    Image(uiImage: img).resizable().scaledToFit()
                }
            }
            .onTapGesture { viewing = nil }
        }
        .alert(message ?? "", isPresented: Binding(get: { message != nil }, set: { if !$0 { message = nil } })) {
            Button("OK", role: .cancel) {}
        }
    }

    private func addItem() {
        let v = newItem.trimmingCharacters(in: .whitespaces)
        guard !v.isEmpty else { return }
        idea.checklist.append(CheckItem(text: v))
        newItem = ""
    }

    private func startDictation() {
        let base = idea.notes.isEmpty || idea.notes.hasSuffix(" ") || idea.notes.hasSuffix("\n") ? idea.notes : idea.notes + " "
        dict.start(onText: { text in idea.notes = base + text }, onFail: { message = $0 })
    }
}

// MARK: - Colors

struct ColorsTab: View {
    @Binding var idea: Idea
    @State private var editing: IDBox?

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 0) {
                HStack(spacing: 0) {
                    if idea.palette.isEmpty {
                        Ink.panel.overlay(Text("No colors yet").foregroundStyle(Ink.muted))
                    }
                    ForEach(idea.palette) { Color(hex: $0.hex) }
                }
                .frame(height: 72)
                .clipShape(RoundedRectangle(cornerRadius: 16))
                .overlay(RoundedRectangle(cornerRadius: 16).stroke(Ink.line))
                .padding(.bottom, 10)

                ForEach($idea.palette) { $sw in
                    HStack(spacing: 12) {
                        RoundedRectangle(cornerRadius: 14).fill(Color(hex: sw.hex)).frame(width: 52, height: 52)
                            .overlay(RoundedRectangle(cornerRadius: 14).stroke(Color(hex: "#3A3640")))
                            .onTapGesture { editing = IDBox(id: sw.id) }
                            .accessibilityLabel("Change color")
                        VStack(alignment: .leading, spacing: 2) {
                            TextField("Name this color", text: $sw.label)
                            Text(sw.hex).font(.caption.monospaced()).foregroundStyle(Ink.muted)
                        }
                        Button { idea.palette.removeAll { $0.id == sw.id } } label: {
                            Image(systemName: "xmark").foregroundStyle(Ink.muted).frame(width: 36, height: 36)
                        }
                        .accessibilityLabel("Remove color")
                    }
                    .padding(.vertical, 8)
                    Divider().overlay(Ink.line)
                }

                Button {
                    let s = Swatch(hex: SUGGEST_HEX[idea.palette.count % SUGGEST_HEX.count])
                    idea.palette.append(s)
                    editing = IDBox(id: s.id)
                } label: {
                    Label("Add color", systemImage: "plus").bold()
                        .padding(.horizontal, 16).frame(height: 44)
                        .background(Ink.hl).foregroundStyle(Ink.onHl).clipShape(RoundedRectangle(cornerRadius: 12))
                }
                .padding(.top, 14)
                Text("Name each color the way you think of it, like \"deep red wine with window glints.\" Palette colors also show up as sketch colors.")
                    .font(.footnote).foregroundStyle(Ink.muted).padding(.top, 10)
            }
            .padding(16)
        }
        .scrollDismissesKeyboard(.interactively)
        .background(Ink.bg)
        .sheet(item: $editing) { box in
            ColorPickerSheet(title: "Pick a color", initial: idea.palette.first { $0.id == box.id }?.hex ?? "#FFFFFF") { new in
                if let i = idea.palette.firstIndex(where: { $0.id == box.id }) { idea.palette[i].hex = new }
            }
        }
    }
}

// MARK: - Settings

struct SettingsView: View {
    @Environment(Store.self) private var store
    @Environment(\.dismiss) private var dismiss
    @State private var share: ShareItem?
    @State private var working = false

    var body: some View {
        NavigationStack {
            List {
                Section {
                    Button {
                        working = true
                        DispatchQueue.main.async {
                            if let url = store.exportZip() { share = ShareItem(items: [url]) }
                            working = false
                        }
                    } label: {
                        HStack { Text("Export backup"); Spacer(); if working { ProgressView() } }
                    }
                    Button("Reload from Files") { store.load() }
                } footer: {
                    Text("Everything stays on this iPhone. Your ideas also appear in the Files app under On My iPhone › Inkling. Copy that folder to back up. To restore, copy it back in and tap Reload from Files.")
                }
                Section("About transcription") {
                    Text("Voice memos and dictation use your iPhone's built-in speech recognition, the same engine as keyboard dictation. Inkling asks for the on-device version when your iPhone has it. No AI chatbot or outside AI service is involved, and transcripts are always editable.")
                        .font(.footnote).foregroundStyle(Ink.muted)
                }
                Section("Sideloaded app") {
                    Text("Signed with a free Apple ID, the app stops opening after 7 days. Reinstall the newest Inkling.ipa over it before then. Your ideas stay as long as you don't delete the app.")
                        .font(.footnote).foregroundStyle(Ink.muted)
                }
            }
            .navigationTitle("Backup and info")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
            .sheet(item: $share) { ActivityView(items: $0.items) }
        }
    }
}
