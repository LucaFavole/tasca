import UIKit
import XCTest

/// A screenshot's pixels, read in points from the top left, for what no label tells: the colour of the bars above and
/// below Tasca, whether a theme is dark, and whether the status bar's clock can be read.
struct Picture {
    /// The screen in points, and how many pixels make a point.
    let size: CGSize
    let scale: CGFloat
    private let width: Int
    private let height: Int
    private let bytes: [UInt8]

    init(_ screenshot: XCUIScreenshot) {
        let image = screenshot.image
        let picture = image.cgImage!
        let columns = picture.width
        let rows = picture.height
        var data = [UInt8](repeating: 0, count: columns * rows * 4)
        data.withUnsafeMutableBytes { buffer in
            let context = CGContext(
                data: buffer.baseAddress, width: columns, height: rows, bitsPerComponent: 8, bytesPerRow: columns * 4,
                space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue
            )
            context?.draw(picture, in: CGRect(x: 0, y: 0, width: columns, height: rows))
        }
        size = image.size
        width = columns
        height = rows
        scale = CGFloat(columns) / image.size.width
        bytes = data
    }

    /// The red, green and blue, from 0 to 255, at [x], [y] in points.
    func rgb(_ x: CGFloat, _ y: CGFloat) -> [Int] {
        let column = min(width - 1, max(0, Int(x * scale)))
        let row = min(height - 1, max(0, Int(y * scale)))
        let at = (row * width + column) * 4
        return [Int(bytes[at]), Int(bytes[at + 1]), Int(bytes[at + 2])]
    }

    /// The luminance at [x], [y], from 0 for black to 1 for white.
    func luminance(_ x: CGFloat, _ y: CGFloat) -> Double {
        Picture.luminance(rgb(x, y))
    }

    /// The share of the points on a grid of [step] points, below the status bar, whose colour differs from [other]'s
    /// by more than [limit] in a channel.
    func changed(from other: Picture, step: CGFloat = 8, limit: Int = 24) -> Double {
        var changed = 0
        var total = 0
        var y: CGFloat = 60
        while y < size.height {
            var x: CGFloat = 0
            while x < size.width {
                total += 1
                if Picture.distance(rgb(x, y), other.rgb(x, y)) > limit { changed += 1 }
                x += step
            }
            y += step
        }
        return total == 0 ? 0 : Double(changed) / Double(total)
    }

    /// The status bar's clock against what is behind it: the contrast between the colour at the bar's left edge and
    /// the pixel least like it where the clock is drawn, on the left of the bar. Also both colours, for the record.
    func clockContrast() -> (contrast: Double, behind: [Int], clock: [Int]) {
        let behind = rgb(8, 14)
        let behindLuminance = Picture.luminance(behind)
        var clock = behind
        var most = 0.0
        var y: CGFloat = 12
        while y < 48 {
            var x: CGFloat = 24
            while x < 130 {
                let here = rgb(x, y)
                let difference = abs(Picture.luminance(here) - behindLuminance)
                if difference > most {
                    most = difference
                    clock = here
                }
                x += 1 / scale
            }
            y += 1 / scale
        }
        return (Picture.contrast(Picture.luminance(clock), behindLuminance), behind, clock)
    }

    /// WCAG's relative luminance of a colour, from 0 to 1.
    static func luminance(_ rgb: [Int]) -> Double {
        let linear = rgb.map { value -> Double in
            let channel = Double(value) / 255
            return channel <= 0.03928 ? channel / 12.92 : pow((channel + 0.055) / 1.055, 2.4)
        }
        return 0.2126 * linear[0] + 0.7152 * linear[1] + 0.0722 * linear[2]
    }

    /// WCAG's contrast ratio between two luminances: 1 for none, 21 for black on white.
    static func contrast(_ first: Double, _ second: Double) -> Double {
        (max(first, second) + 0.05) / (min(first, second) + 0.05)
    }

    /// The largest difference in one channel between two colours.
    static func distance(_ first: [Int], _ second: [Int]) -> Int {
        zip(first, second).map { abs($0 - $1) }.max() ?? 0
    }
}
