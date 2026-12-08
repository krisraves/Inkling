import Foundation
import Observation
import UIKit

let CANVAS = CGSize(width: 1200, height: 1600)
let MEDIA = ["Painting", "Drawing", "Digital", "Sculpture", "Mixed media", "Photo", "Other"]
let PRESET_HEX = ["#FFFFFF", "#111111", "#E8442E", "#F5C542", "#3F7BE0", "#8B5CF6", "#A8D8FF", "#EFE4CF", "#3AA76D", "#7A1F2B"]
let BG_PRESETS = ["#111014", "#000000", "#F4ECDC", "#FFFFFF", "#2B1B3D", "#1E2A44", "#A8D8FF", "#3A0F18", "#6B6B6B", "#E9D5B5"]
let SUGGEST_HEX = ["#5B3A8C", "#A8D8FF", "#EFE4CF", "#7A1F2B", "#F5C542"]

/// One stroke, in a fixed 1200 x 1600 page so it looks the same on every screen. Same format as the Android app.
struct Stroke: Codable, Hashable {
    var tool = "pen"
    var color = "#FFFFFF"
    var size: CGFloat = 5
    var pressure = false
    var pts: [CGFloat] = []   // x, y, pressure triples
    var clear = false
    var opacity: CGFloat = 1
}

struct CheckItem: Codable, Identifiable, Hashable {
    var id = UUID().uuidString
    var text: String
    var done = false
}

struct Swatch: Codable, Identifiable, Hashable {
    var id = UUID().uuidString
    var hex: String
    var label = ""
}

struct Memo: Codable, Identifiable, Hashable {
    var id: String
    var created: Date
    var duration: Double
    var transcript = ""
}

struct Idea: Codable, Identifiable, Hashable {
    var id = UUID().uuidString
    var title = ""
    var medium = ""
    var notes = ""
    var created = Date()
    var updated = Date()
    var checklist: [CheckItem] = []
    var palette: [Swatch] = []
    var memos: [Memo] = []
    var photos: [String] = []
    var background = "#111014"
    var hasSketch = false

    init() {}

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(String.self, forKey: .id)
        title = try c.decodeIfPresent(String.self, forKey: .title) ?? ""
        medium = try c.decodeIfPresent(String.self, forKey: .medium) ?? ""
        notes = try c.decodeIfPresent(String.self, forKey: .notes) ?? ""
        created = try c.decodeIfPresent(Date.self, forKey: .created) ?? Date()
        updated = try c.decodeIfPresent(Date.self, forKey: .updated) ?? created
        checklist = try c.decodeIfPresent([CheckItem].self, forKey: .checklist) ?? []
        palette = try c.decodeIfPresent([Swatch].self, forKey: .palette) ?? []
        memos = try c.decodeIfPresent([Memo].self, forKey: .memos) ?? []
        photos = try c.decodeIfPresent([String].self, forKey: .photos) ?? []
        background = try c.decodeIfPresent(String.self, forKey: .background) ?? "#111014"
        hasSketch = try c.decodeIfPresent(Bool.self, forKey: .hasSketch) ?? false
    }

    var isBlank: Bool {
        title.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty &&
            notes.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty &&
            !hasSketch && checklist.isEmpty && palette.isEmpty && memos.isEmpty && photos.isEmpty
    }

    var searchText: String {
        ([title, notes, medium] + checklist.map(\.text) + palette.map(\.label) + memos.map(\.transcript))
            .joined(separator: " ").lowercased()
    }
}

/// Everything lives in the app's Documents folder, which also shows in the Files app.
@Observable
final class Store {
    var ideas: [Idea] = []
    var pens: [String] = PRESET_HEX
    var thumbVersion = 0

    @ObservationIgnored let root: URL
    @ObservationIgnored private var pending: [String: DispatchWorkItem] = [:]
    @ObservationIgnored private let io = DispatchQueue(label: "inkling.io")

    init() {
        root = FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
        for d in ["ideas", "drawings", "audio", "photos", "thumbs"] {
            try? FileManager.default.createDirectory(at: root.appendingPathComponent(d), withIntermediateDirectories: true)
        }
        load()
    }

    func dir(_ name: String) -> URL { root.appendingPathComponent(name) }
    func ideaURL(_ id: String) -> URL { dir("ideas").appendingPathComponent("\(id).json") }
    func drawingURL(_ id: String) -> URL { dir("drawings").appendingPathComponent("\(id).json") }
    func thumbURL(_ id: String) -> URL { dir("thumbs").appendingPathComponent("\(id).png") }
    func audioURL(_ id: String) -> URL { dir("audio").appendingPathComponent("\(id).m4a") }
    func photoURL(_ name: String) -> URL { dir("photos").appendingPathComponent(name) }

    func load() {
        let files = (try? FileManager.default.contentsOfDirectory(at: dir("ideas"), includingPropertiesForKeys: nil)) ?? []
        ideas = files.filter { $0.pathExtension == "json" }.compactMap { url in
            guard let data = try? Data(contentsOf: url) else { return nil }
            return try? JSONDecoder().decode(Idea.self, from: data)
        }
        if let data = try? Data(contentsOf: root.appendingPathComponent("pens.json")),
           let saved = try? JSONDecoder().decode([String].self, from: data), !saved.isEmpty {
            pens = saved
        }
        thumbVersion += 1
    }

    func index(_ id: String) -> Int? { ideas.firstIndex { $0.id == id } }

    func create() -> Idea {
        let i = Idea()
        ideas.append(i)
        return i
    }

    func update(_ idea: Idea) {
        guard let i = index(idea.id) else { return }
        var n = idea
        n.updated = Date()
        ideas[i] = n
        scheduleSave(n.id)
    }

    func scheduleSave(_ id: String) {
        pending[id]?.cancel()
        let w = DispatchWorkItem { [weak self] in self?.saveNow(id) }
        pending[id] = w
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.5, execute: w)
    }

    func saveNow(_ id: String) {
        pending[id]?.cancel()
        guard let i = index(id) else { return }
        let idea = ideas[i]
        let url = ideaURL(id)
        io.async {
            if let data = try? JSONEncoder().encode(idea) { try? data.write(to: url, options: .atomic) }
        }
    }

    func savePens() {
        let pens = self.pens
        let url = root.appendingPathComponent("pens.json")
        io.async { if let data = try? JSONEncoder().encode(pens) { try? data.write(to: url, options: .atomic) } }
    }

    func delete(_ id: String) {
        guard let i = index(id) else { return }
        let idea = ideas.remove(at: i)
        pending[id]?.cancel()
        let urls = [ideaURL(id), drawingURL(id), thumbURL(id)] + idea.memos.map { audioURL($0.id) } + idea.photos.map { photoURL($0) }
        io.async { urls.forEach { try? FileManager.default.removeItem(at: $0) } }
    }

    func loadDrawing(_ id: String) -> [Stroke] {
        guard let data = try? Data(contentsOf: drawingURL(id)), let d = try? JSONDecoder().decode([Stroke].self, from: data) else { return [] }
        return d
    }

    @ObservationIgnored private var pendingDrawing: [String: DispatchWorkItem] = [:]

    func saveDrawing(_ id: String, _ drawing: [Stroke], now: Bool = false) {
        pendingDrawing[id]?.cancel()
        let url = drawingURL(id)
        let write = { [io = self.io] in
            guard let data = try? JSONEncoder().encode(drawing) else { return }
            io.async { try? data.write(to: url, options: .atomic) }
        }
        if now { write(); return }
        let w = DispatchWorkItem(block: write)
        pendingDrawing[id] = w
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.6, execute: w)
    }

    func writeThumb(_ idea: Idea, drawing: [Stroke]) {
        let url = thumbURL(idea.id)
        if drawing.isEmpty || drawing.last?.clear == true {
            try? FileManager.default.removeItem(at: url)
        } else if let data = Render.image(drawing, background: idea.background, scale: 0.25).pngData() {
            try? data.write(to: url, options: .atomic)
        }
        thumbVersion += 1
    }

    func importPhoto(_ data: Data) -> String? {
        guard let img = UIImage(data: data) else { return nil }
        let k = min(1, 1600 / max(img.size.width, img.size.height))
        let size = CGSize(width: max(1, img.size.width * k), height: max(1, img.size.height * k))
        let fmt = UIGraphicsImageRendererFormat()
        fmt.scale = 1
        let out = UIGraphicsImageRenderer(size: size, format: fmt).image { _ in img.draw(in: CGRect(origin: .zero, size: size)) }
        guard let jpg = out.jpegData(compressionQuality: 0.85) else { return nil }
        let name = UUID().uuidString + ".jpg"
        do { try jpg.write(to: photoURL(name)) } catch { return nil }
        return name
    }

    func duplicate(_ src: Idea, drawing: [Stroke]) -> Idea {
        var copy = src
        copy.id = UUID().uuidString
        copy.title = (src.title.isEmpty ? "Untitled idea" : src.title) + " copy"
        copy.created = Date(); copy.updated = Date()
        let fm = FileManager.default
        copy.memos = src.memos.map { m in
            var n = m
            n.id = UUID().uuidString
            try? fm.copyItem(at: audioURL(m.id), to: audioURL(n.id))
            return n
        }
        copy.photos = src.photos.map { p in
            let n = UUID().uuidString + ".jpg"
            try? fm.copyItem(at: photoURL(p), to: photoURL(n))
            return n
        }
        ideas.append(copy)
        saveDrawing(copy.id, drawing, now: true)
        saveNow(copy.id)
        writeThumb(copy, drawing: drawing)
        return copy
    }

    /// Zips the whole Documents folder using the system's built-in zipping.
    func exportZip() -> URL? {
        var out: URL?
        var err: NSError?
        let stamp = Date().formatted(.iso8601.year().month().day())
        NSFileCoordinator().coordinate(readingItemAt: root, options: .forUploading, error: &err) { zipURL in
            let dest = FileManager.default.temporaryDirectory.appendingPathComponent("inkling-backup-\(stamp).zip")
            try? FileManager.default.removeItem(at: dest)
            if (try? FileManager.default.copyItem(at: zipURL, to: dest)) != nil { out = dest }
        }
        return out
    }
}

enum Render {
    static func image(_ drawing: [Stroke], background: String, scale: CGFloat) -> UIImage {
        let size = CGSize(width: CANVAS.width * scale, height: CANVAS.height * scale)
        let fmt = UIGraphicsImageRendererFormat()
        fmt.scale = 1
        fmt.opaque = false
        // Ink goes on its own transparent layer first so the eraser can't erase the background.
        let ink = UIGraphicsImageRenderer(size: size, format: fmt).image { ctx in
            ctx.cgContext.scaleBy(x: scale, y: scale)
            drawing.forEach { PenRender.draw($0, in: ctx.cgContext) }
        }
        return UIGraphicsImageRenderer(size: size, format: fmt).image { ctx in
            UIColor(hex: background).setFill()
            ctx.fill(CGRect(origin: .zero, size: size))
            ink.draw(in: CGRect(origin: .zero, size: size))
        }
    }
}
