import SwiftUI
import UIKit

/// Draws strokes the same way the Android app does.
enum PenRender {
    static func width(_ s: Stroke) -> CGFloat {
        switch s.tool {
        case "marker": return s.size * 3
        case "eraser": return s.size * 2.5
        default: return s.size
        }
    }

    static func draw(_ s: Stroke, in c: CGContext) {
        if s.clear {
            c.clear(CGRect(x: -100_000, y: -100_000, width: 200_000, height: 200_000))
            return
        }
        guard s.pts.count >= 3 else { return }
        c.saveGState()
        defer { c.restoreGState() }
        if s.tool == "eraser" {
            c.setBlendMode(.clear)
            raw(s, in: c)
            return
        }
        // Opacity is applied to the whole stroke at once so overlaps don't get darker.
        let a = (s.tool == "marker" ? 0.42 : 1) * min(max(s.opacity, 0.05), 1)
        if a < 1 {
            c.setAlpha(a)
            c.beginTransparencyLayer(auxiliaryInfo: nil)
            raw(s, in: c)
            c.endTransparencyLayer()
        } else {
            raw(s, in: c)
        }
    }

    private static func raw(_ s: Stroke, in c: CGContext) {
        let col = UIColor(hex: s.color).cgColor
        c.setStrokeColor(col)
        c.setFillColor(col)
        c.setLineCap(.round)
        c.setLineJoin(.round)
        let w = width(s)
        let n = s.pts.count / 3
        func pt(_ i: Int) -> CGPoint { CGPoint(x: s.pts[i * 3], y: s.pts[i * 3 + 1]) }
        func pr(_ i: Int) -> CGFloat { s.pts[i * 3 + 2] }
        if n == 1 {
            let p = pt(0)
            c.fillEllipse(in: CGRect(x: p.x - w / 2, y: p.y - w / 2, width: w, height: w))
            return
        }
        if s.tool == "marker" || !s.pressure {
            c.setLineWidth(w)
            c.beginPath()
            c.move(to: pt(0))
            if n > 2 {
                for i in 1..<(n - 1) {
                    let a = pt(i), b = pt(i + 1)
                    c.addQuadCurve(to: CGPoint(x: (a.x + b.x) / 2, y: (a.y + b.y) / 2), control: a)
                }
            }
            c.addLine(to: pt(n - 1))
            c.strokePath()
        } else {
            var m = pt(0)
            for i in 1..<n {
                let a = pt(i)
                let next: CGPoint
                if i < n - 1 {
                    let b = pt(i + 1)
                    next = CGPoint(x: (a.x + b.x) / 2, y: (a.y + b.y) / 2)
                } else {
                    next = a
                }
                c.setLineWidth(max(0.6, w * (0.25 + pr(i) * 1.25)))
                c.beginPath()
                c.move(to: m)
                c.addQuadCurve(to: next, control: a)
                c.strokePath()
                m = next
            }
        }
    }
}

struct PenSettings {
    var tool: String
    var color: String
    var size: CGFloat
    var opacity: CGFloat
}

/// The drawing surface. Finished strokes live in a bitmap; the stroke in progress is drawn on top.
final class SketchCanvasView: UIView {
    var strokes: [Stroke] = []
    var settings: () -> PenSettings = { PenSettings(tool: "pen", color: "#FFFFFF", size: 5, opacity: 1) }
    var onCommit: (Stroke) -> Void = { _ in }

    private var ctx: CGContext?
    private var ctxSize: CGSize = .zero
    private var active: Stroke?
    private var tracked: UITouch?

    override init(frame: CGRect) {
        super.init(frame: frame)
        isMultipleTouchEnabled = true
        isOpaque = false
        backgroundColor = .clear
        contentMode = .redraw
    }

    required init?(coder: NSCoder) { fatalError("not used") }

    private var pxScale: CGFloat { window?.screen.scale ?? UIScreen.main.scale }

    func rebuild() {
        ctxSize = bounds.size
        let w = Int(bounds.width * pxScale), h = Int(bounds.height * pxScale)
        guard w > 0, h > 0, let space = CGColorSpace(name: CGColorSpace.sRGB),
              let c = CGContext(data: nil, width: w, height: h, bitsPerComponent: 8, bytesPerRow: 0, space: space,
                                bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)
        else { ctx = nil; return }
        c.translateBy(x: 0, y: CGFloat(h))
        c.scaleBy(x: CGFloat(w) / CANVAS.width, y: -CGFloat(h) / CANVAS.height)
        c.setShouldAntialias(true)
        strokes.forEach { PenRender.draw($0, in: c) }
        ctx = c
        setNeedsDisplay()
    }

    override func layoutSubviews() {
        super.layoutSubviews()
        if bounds.size != ctxSize { rebuild() }
    }

    override func draw(_ rect: CGRect) {
        guard let g = UIGraphicsGetCurrentContext() else { return }
        if let img = ctx?.makeImage() { UIImage(cgImage: img).draw(in: bounds) }
        if let a = active, a.tool != "eraser" {
            g.saveGState()
            g.scaleBy(x: bounds.width / CANVAS.width, y: bounds.height / CANVAS.height)
            PenRender.draw(a, in: g)
            g.restoreGState()
        }
    }

    // MARK: touches

    private func liveTouches(_ event: UIEvent?) -> Int {
        event?.allTouches?.filter { $0.phase != .ended && $0.phase != .cancelled }.count ?? 1
    }

    private func add(_ t: UITouch, stylus: Bool) {
        guard bounds.width > 0, bounds.height > 0 else { return }
        let p = t.location(in: self)
        let force: CGFloat = stylus && t.maximumPossibleForce > 0 ? t.force / t.maximumPossibleForce : 0.5
        active?.pts.append(contentsOf: [p.x / bounds.width * CANVAS.width, p.y / bounds.height * CANVAS.height, force])
        if let a = active, a.tool == "eraser", let c = ctx {
            let n = a.pts.count
            var tail = a
            tail.pts = Array(a.pts[max(0, n - 9)..<n])
            tail.pressure = false
            PenRender.draw(tail, in: c)
        }
        setNeedsDisplay()
    }

    private func cancel() {
        let wasEraser = active?.tool == "eraser"
        active = nil
        tracked = nil
        if wasEraser { rebuild() } else { setNeedsDisplay() }
    }

    override func touchesBegan(_ touches: Set<UITouch>, with event: UIEvent?) {
        if liveTouches(event) > 1 { cancel(); return }   // a second finger means a pinch or a palm
        guard active == nil, let t = touches.first else { return }
        let s = settings()
        let stylus = t.type == .pencil
        active = Stroke(tool: s.tool, color: s.color, size: s.size, pressure: stylus, pts: [], clear: false, opacity: s.opacity)
        tracked = t
        add(t, stylus: stylus)
    }

    override func touchesMoved(_ touches: Set<UITouch>, with event: UIEvent?) {
        if liveTouches(event) > 1 { cancel(); return }
        guard let t = tracked, touches.contains(t), let a = active else { return }
        for ct in event?.coalescedTouches(for: t) ?? [t] { add(ct, stylus: a.pressure) }
    }

    override func touchesEnded(_ touches: Set<UITouch>, with event: UIEvent?) {
        guard let t = tracked, touches.contains(t), var a = active else { return }
        add(t, stylus: a.pressure)
        a = active ?? a
        active = nil
        tracked = nil
        if a.tool != "eraser", let c = ctx { PenRender.draw(a, in: c) }
        strokes.append(a)
        setNeedsDisplay()
        onCommit(a)
    }

    override func touchesCancelled(_ touches: Set<UITouch>, with event: UIEvent?) {
        if let t = tracked, touches.contains(t) { cancel() }
    }
}

final class SketchModel: ObservableObject {
    @Published var tool = "pen"
    @Published var color = "#FFFFFF"
    @Published var size: CGFloat = 5
    @Published var opacity: CGFloat = 1
    @Published private(set) var strokes: [Stroke] = []
    @Published private(set) var redoStack: [Stroke] = []
    let view = SketchCanvasView()
    var onChange: ([Stroke]) -> Void = { _ in }

    init() {
        view.settings = { [unowned self] in PenSettings(tool: tool, color: color, size: size, opacity: opacity) }
        view.onCommit = { [unowned self] s in
            strokes.append(s)
            redoStack = []
            onChange(strokes)
        }
    }

    var hasSketch: Bool { !(strokes.isEmpty || strokes.last?.clear == true) }

    func load(_ s: [Stroke]) {
        strokes = s
        redoStack = []
        view.strokes = s
        view.rebuild()
    }

    private func sync() {
        view.strokes = strokes
        view.rebuild()
        onChange(strokes)
    }

    func undo() {
        guard let last = strokes.popLast() else { return }
        redoStack.append(last)
        sync()
    }

    func redo() {
        guard let s = redoStack.popLast() else { return }
        strokes.append(s)
        sync()
    }

    /// Clearing is a stroke too, so Undo brings the drawing back.
    @discardableResult
    func clear() -> Bool {
        guard hasSketch else { return false }
        strokes.append(Stroke(clear: true))
        redoStack = []
        sync()
        return true
    }
}

struct CanvasRep: UIViewRepresentable {
    let model: SketchModel
    func makeUIView(context: Context) -> SketchCanvasView { model.view }
    func updateUIView(_ v: SketchCanvasView, context: Context) {}
}

/// A color in the row under the canvas: a shared pen slot, a palette color, or a one-off color.
struct Slot: Identifiable, Hashable {
    let color: String
    let kind: String
    let index: Int
    var id: String { "\(kind)-\(index)-\(color)" }
}

struct SketchTab: View {
    @Binding var idea: Idea
    @ObservedObject var model: SketchModel
    @Environment(Store.self) private var store
    @State private var picker = false
    @State private var bgPicker = false
    @State private var editing: Slot?
    @State private var note: String?

    private var slots: [Slot] {
        let pens = store.pens.enumerated().map { Slot(color: $0.element, kind: "pen", index: $0.offset) }
        var seen = Set(store.pens)
        var pal: [Slot] = []
        for (i, s) in idea.palette.enumerated() where !seen.contains(s.hex) {
            seen.insert(s.hex)
            pal.append(Slot(color: s.hex, kind: "palette", index: i))
        }
        let all = pal + pens
        return all.contains { $0.color == model.color } ? all : [Slot(color: model.color, kind: "current", index: -1)] + all
    }

    var body: some View {
        VStack(spacing: 8) {
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 6) {
                    toolButton("pencil.tip", "Pen", on: model.tool == "pen") { model.tool = "pen" }
                    toolButton("highlighter", "Highlighter", on: model.tool == "marker") { model.tool = "marker" }
                    toolButton("eraser", "Eraser", on: model.tool == "eraser") { model.tool = "eraser" }
                    Rectangle().fill(Ink.line).frame(width: 1, height: 28)
                    toolButton("arrow.uturn.backward", "Undo", enabled: !model.strokes.isEmpty) { model.undo() }
                    toolButton("arrow.uturn.forward", "Redo", enabled: !model.redoStack.isEmpty) { model.redo() }
                    toolButton("trash", "Clear page") { if model.clear() { flash("Page cleared. Undo brings it back.") } }
                    Button { bgPicker = true } label: {
                        RoundedRectangle(cornerRadius: 6).fill(Color(hex: idea.background))
                            .overlay(RoundedRectangle(cornerRadius: 6).stroke(Ink.text, lineWidth: 2))
                            .frame(width: 24, height: 24)
                            .frame(width: 44, height: 44).background(Ink.panel).clipShape(RoundedRectangle(cornerRadius: 12))
                    }
                    .accessibilityLabel("Background color")
                }
                .padding(.horizontal, 10)
            }

            GeometryReader { geo in
                let w = min(geo.size.width, geo.size.height * 0.75)
                ZStack {
                    Color(hex: idea.background)
                    CanvasRep(model: model)
                }
                .frame(width: w, height: w / 0.75)
                .clipShape(RoundedRectangle(cornerRadius: 6))
                .overlay(RoundedRectangle(cornerRadius: 6).stroke(Color(hex: "#2C2932")))
                .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
            .padding(.horizontal, 10)
            .overlay(alignment: .bottom) {
                if let note {
                    Text(note).font(.footnote.bold()).padding(.horizontal, 14).padding(.vertical, 8)
                        .background(Ink.text).foregroundStyle(Ink.bg).clipShape(Capsule()).padding(.bottom, 12)
                }
            }

            HStack(spacing: 12) {
                Circle().fill(Color(hex: model.color).opacity(model.opacity))
                    .frame(width: min(max(model.size * 0.3, 3), 30), height: min(max(model.size * 0.3, 3), 30))
                    .frame(width: 32, height: 32)
                VStack(alignment: .leading, spacing: 0) {
                    Text("Size \(Int(model.size))").font(.caption2).foregroundStyle(Ink.muted)
                    Slider(value: $model.size, in: 1...120)
                }
                VStack(alignment: .leading, spacing: 0) {
                    Text("Opacity \(Int((model.opacity * 100).rounded()))%").font(.caption2).foregroundStyle(Ink.muted)
                    Slider(value: $model.opacity, in: 0.05...1)
                }
            }
            .tint(Ink.hl)
            .padding(.horizontal, 12)

            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: 8) {
                    ForEach(slots) { slot in
                        let on = slot.color == model.color
                        Circle().fill(Color(hex: slot.color))
                            .padding(on ? 4 : 2)
                            .overlay(Circle().stroke(on ? Ink.hl : Color(hex: "#3A3640"), lineWidth: on ? 3 : 2))
                            .frame(width: 34, height: 34)
                            .contentShape(Circle())
                            .onTapGesture { use(slot.color) }
                            .onLongPressGesture(minimumDuration: 0.4) {
                                UIImpactFeedbackGenerator(style: .medium).impactOccurred()
                                editing = slot
                            }
                            .accessibilityLabel("Color \(slot.color)")
                            .accessibilityHint("Hold to change this color")
                    }
                    Circle()
                        .fill(AngularGradient(colors: [Ink.red, Ink.hl, Color(hex: "#3AA76D"), Color(hex: "#3F7BE0"), Color(hex: "#8B5CF6"), Ink.red], center: .center))
                        .frame(width: 34, height: 34)
                        .onTapGesture { picker = true }
                        .accessibilityLabel("Custom color")
                }
                .padding(.horizontal, 12).padding(.vertical, 4)
            }
            .padding(.bottom, 6)
        }
        .padding(.top, 6)
        .sheet(isPresented: $picker) {
            ColorPickerSheet(title: "Pick a color", initial: model.color) { use($0) }
        }
        .sheet(isPresented: $bgPicker) {
            ColorPickerSheet(title: "Background color", initial: idea.background, presets: BG_PRESETS) { new in
                idea.background = new
                let light = UIColor(hex: new).isLight
                if light && model.color == "#FFFFFF" { model.color = "#111111" }
                if !light && model.color == "#111111" { model.color = "#FFFFFF" }
            }
        }
        .sheet(item: $editing) { slot in
            ColorPickerSheet(title: "Change this color", initial: slot.color) { new in
                switch slot.kind {
                case "pen":
                    if store.pens.indices.contains(slot.index) { store.pens[slot.index] = new; store.savePens() }
                case "palette":
                    if idea.palette.indices.contains(slot.index) { idea.palette[slot.index].hex = new }
                default: break
                }
                use(new)
            }
        }
    }

    private func use(_ c: String) {
        model.color = c
        if model.tool == "eraser" { model.tool = "pen" }
    }

    private func flash(_ text: String) {
        withAnimation { note = text }
        DispatchQueue.main.asyncAfter(deadline: .now() + 2) { withAnimation { note = nil } }
    }

    private func toolButton(_ icon: String, _ label: String, on: Bool = false, enabled: Bool = true, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Image(systemName: icon).font(.system(size: 18, weight: .semibold))
                .frame(width: 44, height: 44)
                .background(on ? Ink.text : Ink.panel)
                .foregroundStyle(on ? Ink.bg : Ink.text)
                .clipShape(RoundedRectangle(cornerRadius: 12))
        }
        .disabled(!enabled)
        .opacity(enabled ? 1 : 0.3)
        .accessibilityLabel(label)
    }
}
