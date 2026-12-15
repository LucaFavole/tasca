// Measures how long the screen moves after each tap a UI test marked, in a video that `simctl io recordVideo` made.
// Usage: swift frames.swift <video.mp4> <marks.json> <Unix time the recording started>
// marks.json is a list of {"label": ..., "time": <Unix time just before the tap>}. For each mark, over four seconds, it
// prints when the screen first changed and when it last changed, in seconds after the mark, and how many sampled frames
// changed: a slide takes a few tenths of a second over many frames, and with Reduce Motion the change is one frame.
import AVFoundation
import CoreGraphics
import Foundation

let arguments = CommandLine.arguments
let video = AVURLAsset(url: URL(fileURLWithPath: arguments[1]))
let marks = (try JSONSerialization.jsonObject(with: Data(contentsOf: URL(fileURLWithPath: arguments[2])))) as? [[String: Any]] ?? []
let start = Double(arguments[3]) ?? 0

let frames = AVAssetImageGenerator(asset: video)
frames.requestedTimeToleranceBefore = .zero
frames.requestedTimeToleranceAfter = .zero
let width = 60, height = 130

/// The frame shown [seconds] into the video, shrunk to width × height pixels of RGBA.
func pixels(at seconds: Double) -> [UInt8]? {
    guard seconds >= 0, let image = try? frames.copyCGImage(at: CMTime(seconds: seconds, preferredTimescale: 600), actualTime: nil) else {
        return nil
    }
    var data = [UInt8](repeating: 0, count: width * height * 4)
    let drawn: Bool = data.withUnsafeMutableBytes { buffer in
        guard let context = CGContext(data: buffer.baseAddress, width: width, height: height, bitsPerComponent: 8, bytesPerRow: width * 4,
                                      space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue) else {
            return false
        }
        context.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
        return true
    }
    return drawn ? data : nil
}

/// Whether more than 0.5% of the pixels differ visibly between two frames.
func differ(_ a: [UInt8], _ b: [UInt8]) -> Bool {
    var changed = 0
    for i in stride(from: 0, to: a.count, by: 4) {
        let distance = abs(Int(a[i]) - Int(b[i])) + abs(Int(a[i + 1]) - Int(b[i + 1])) + abs(Int(a[i + 2]) - Int(b[i + 2]))
        if distance > 30 { changed += 1 }
    }
    return changed * 200 > width * height
}

func seconds(_ value: Double?) -> String { value.map { String(format: "%.2f", $0) } ?? "-" }

print("tap\tfirst change\tlast change\tframes that changed")
for mark in marks {
    let label = mark["label"] as? String ?? "?"
    let at = (mark["time"] as? Double ?? start) - start
    var previous: [UInt8]?
    var first: Double?, last: Double?, changed = 0
    // Thirty samples a second, for four seconds after the mark: the first change can come a second and more later.
    for step in 0..<120 {
        let offset = Double(step) / 30
        guard let now = pixels(at: at + offset) else { continue }
        if let before = previous, differ(before, now) {
            first = first ?? offset
            last = offset
            changed += 1
        }
        previous = now
    }
    print("\(label)\t\(seconds(first))\t\(seconds(last))\t\(changed)")
}
