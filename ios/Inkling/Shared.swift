import SwiftUI
import UIKit

enum Ink {
    static let bg = Color(hex: "#0C0B0E")
    static let panel = Color(hex: "#18161C")
    static let line = Color(hex: "#2A2730")
    static let text = Color(hex: "#F3EFE6")
    static let muted = Color(hex: "#9C96A6")
    static let hl = Color(hex: "#F5C542")
    static let red = Color(hex: "#E8442E")
    static let onHl = Color(hex: "#1A1405")
    static let danger = Color(hex: "#FF7A66")
}

extension UIColor {
    convenience init(hex: String) {
        var s = hex.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: "#", with: "")
        if s.count == 3 { s = s.map { "\($0)\($0)" }.joined() }
        var v: UInt64 = 0x111014
        if s.count == 6 { Scanner(string: s).scanHexInt64(&v) }
        self.init(red: CGFloat((v >> 16) & 0xFF) / 255, green: CGFloat((v >> 8) & 0xFF) / 255, blue: CGFloat(v & 0xFF) / 255, alpha: 1)
    }

    var hex: String {
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        getRed(&r, green: &g, blue: &b, alpha: &a)
        func c(_ x: CGFloat) -> Int { Int((min(max(x, 0), 1) * 255).rounded()) }
        return String(format: "#%02X%02X%02X", c(r), c(g), c(b))
    }

    var isLight: Bool {
        var r: CGFloat = 0, g: CGFloat = 0, b: CGFloat = 0, a: CGFloat = 0
        getRed(&r, green: &g, blue: &b, alpha: &a)
        return 0.299 * r + 0.587 * g + 0.114 * b > 0.59
    }
}

extension Color {
    init(hex: String) { self.init(uiColor: UIColor(hex: hex)) }
}

func shortDate(_ d: Date) -> String {
    Calendar.current.isDateInToday(d)
        ? d.formatted(date: .omitted, time: .shortened)
        : d.formatted(.dateTime.month(.abbreviated).day())
}

func duration(_ t: Double) -> String {
    let s = Int(t.rounded(.down))
    return "\(s / 60):" + String(format: "%02d", s % 60)
}

struct IDBox: Identifiable { let id: String }

/// Wraps Apple's own color picker (grid, spectrum, sliders, eyedropper).
struct UIColorPickerRep: UIViewControllerRepresentable {
    @Binding var color: UIColor

    func makeUIViewController(context: Context) -> UIColorPickerViewController {
        let vc = UIColorPickerViewController()
        vc.supportsAlpha = false
        vc.selectedColor = color
        vc.delegate = context.coordinator
        return vc
    }

    func updateUIViewController(_ vc: UIColorPickerViewController, context: Context) {
        if vc.selectedColor.hex != color.hex { vc.selectedColor = color }
    }

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    final class Coordinator: NSObject, UIColorPickerViewControllerDelegate {
        var parent: UIColorPickerRep
        init(_ p: UIColorPickerRep) { parent = p }
        func colorPickerViewController(_ vc: UIColorPickerViewController, didSelect color: UIColor, continuously: Bool) {
            parent.color = color
        }
    }
}

struct ColorPickerSheet: View {
    let title: String
    let presets: [String]
    let onDone: (String) -> Void
    @State private var color: UIColor
    @Environment(\.dismiss) private var dismiss

    init(title: String, initial: String, presets: [String] = [], onDone: @escaping (String) -> Void) {
        self.title = title
        self.presets = presets
        self.onDone = onDone
        _color = State(initialValue: UIColor(hex: initial))
    }

    var body: some View {
        VStack(spacing: 0) {
            HStack {
                Button("Cancel") { dismiss() }
                Spacer()
                Text(title).font(.headline)
                Spacer()
                Button("Use") { onDone(color.hex); dismiss() }.bold()
            }
            .padding()
            if !presets.isEmpty {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 10) {
                        ForEach(presets, id: \.self) { p in
                            Circle().fill(Color(hex: p)).frame(width: 36, height: 36)
                                .overlay(Circle().stroke(p == color.hex ? Ink.hl : Ink.line, lineWidth: 2.5))
                                .onTapGesture { color = UIColor(hex: p) }
                        }
                    }
                    .padding(.horizontal)
                    .padding(.vertical, 4)
                }
                .padding(.bottom, 8)
            }
            UIColorPickerRep(color: $color)
        }
        .presentationDetents([.large])
    }
}

struct ActivityView: UIViewControllerRepresentable {
    let items: [Any]
    func makeUIViewController(context: Context) -> UIActivityViewController {
        UIActivityViewController(activityItems: items, applicationActivities: nil)
    }
    func updateUIViewController(_ vc: UIActivityViewController, context: Context) {}
}

struct ShareItem: Identifiable {
    let id = UUID()
    let items: [Any]
}

/// Wraps chips onto as many lines as they need.
struct Flow: Layout {
    var spacing: CGFloat = 8

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let maxW = proposal.width ?? .infinity
        var x: CGFloat = 0, y: CGFloat = 0, rowH: CGFloat = 0, widest: CGFloat = 0
        for s in subviews {
            let sz = s.sizeThatFits(.unspecified)
            if x + sz.width > maxW && x > 0 { x = 0; y += rowH + spacing; rowH = 0 }
            x += sz.width + spacing
            rowH = max(rowH, sz.height)
            widest = max(widest, x - spacing)
        }
        return CGSize(width: proposal.width ?? widest, height: y + rowH)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var x = bounds.minX, y = bounds.minY, rowH: CGFloat = 0
        for s in subviews {
            let sz = s.sizeThatFits(.unspecified)
            if x + sz.width > bounds.maxX && x > bounds.minX { x = bounds.minX; y += rowH + spacing; rowH = 0 }
            s.place(at: CGPoint(x: x, y: y), proposal: ProposedViewSize(sz))
            x += sz.width + spacing
            rowH = max(rowH, sz.height)
        }
    }
}

struct Chip: View {
    let text: String
    let on: Bool
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            Text(text).font(.subheadline.weight(on ? .bold : .regular))
                .padding(.horizontal, 14).frame(height: 36)
                .background(on ? Ink.hl : Ink.panel)
                .foregroundStyle(on ? Ink.onHl : Ink.muted)
                .clipShape(Capsule())
                .overlay(Capsule().stroke(on ? Ink.hl : Ink.line))
        }
        .buttonStyle(.plain)
    }
}

struct SectionLabel: View {
    let text: String
    init(_ t: String) { text = t }
    var body: some View {
        Text(text).font(.footnote.bold()).foregroundStyle(Ink.muted).padding(.top, 18).padding(.bottom, 4)
    }
}
