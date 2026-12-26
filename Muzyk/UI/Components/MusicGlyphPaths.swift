import CoreGraphics
import Foundation

// Auto-generated from Muzyk Android vector drawables (including Bravura SMuFL glyphs).
// SMuFL metrics: unitsPerEm = 1000, 1 staff space (lineGap) = 250 units.

enum MuzykMusicMetrics {
    static let smuflUnitsPerLineGap: CGFloat = 250.0
    static let noteheadWidthRatio: CGFloat = 295.0 / 250.0
    static let wholeNoteheadWidthRatio: CGFloat = 422.0 / 250.0
}

struct VectorSubPath {
    let pathData: String
    let evenOdd: Bool
    let translateX: CGFloat
    let translateY: CGFloat
}

final class MusicGlyph {
    let name: String
    let viewportWidth: CGFloat
    let viewportHeight: CGFloat
    let subPaths: [VectorSubPath]
    private lazy var cachedCGPaths: [(CGPath, Bool)] = {
        subPaths.map { sp in
            let p = SvgPathParser.parse(sp.pathData, translateX: sp.translateX, translateY: sp.translateY)
            return (p, sp.evenOdd)
        }
    }()

    init(name: String, viewportWidth: CGFloat, viewportHeight: CGFloat, subPaths: [VectorSubPath]) {
        self.name = name
        self.viewportWidth = viewportWidth
        self.viewportHeight = viewportHeight
        self.subPaths = subPaths
    }

    /// Exposes parsed paths for unit tests and drawing.
    var parsedPaths: [(path: CGPath, evenOdd: Bool)] { cachedCGPaths }

    func draw(in ctx: CGContext, rect: CGRect, color: CGColor) {
        guard viewportWidth > 0, viewportHeight > 0, rect.width > 0, rect.height > 0 else { return }
        ctx.saveGState()
        ctx.translateBy(x: rect.origin.x, y: rect.origin.y)
        ctx.scaleBy(x: rect.width / viewportWidth, y: rect.height / viewportHeight)
        ctx.setFillColor(color)
        for (path, evenOdd) in cachedCGPaths {
            ctx.addPath(path)
            ctx.fillPath(using: evenOdd ? .evenOdd : .winding)
        }
        ctx.restoreGState()
    }
}

enum MusicGlyphs {
    static let bassClef = MusicGlyph(
        name: "bassClef",
        viewportWidth: 18.0,
        viewportHeight: 20.0,
        subPaths: [
            VectorSubPath(pathData: "M 248.25999,536.80200 C 248.26766,537.17138 248.11044,537.54065 247.82878,537.78185 C 247.46853,538.11076 246.91933,538.17813 246.47048,538.01071 C 246.02563,537.83894 245.69678,537.39883 245.67145,536.92060 C 245.63767,536.54689 245.75685,536.15479 246.02747,535.88867 C 246.28257,535.61680 246.66244,535.48397 247.03147,535.50645 C 247.41131,535.51452 247.77805,535.70601 248.00489,536.01019 C 248.17962,536.23452 248.26238,536.51954 248.25999,536.80200 z", evenOdd: false, translateX: -230.948, translateY: -533.656574644),
            VectorSubPath(pathData: "M 248.25999,542.64502 C 248.26772,543.01469 248.11076,543.38446 247.82878,543.62585 C 247.46853,543.95476 246.91933,544.02213 246.47048,543.85472 C 246.02537,543.68288 245.69655,543.24237 245.67145,542.76389 C 245.63651,542.38990 245.76354,542.00308 246.02700,541.73300 C 246.27663,541.45454 246.66060,541.32790 247.02845,541.34950 C 247.51230,541.36282 247.95159,541.69251 248.15162,542.12465 C 248.22565,542.28740 248.26043,542.46657 248.25999,542.64502 z", evenOdd: false, translateX: -230.948, translateY: -533.656574644),
            VectorSubPath(pathData: "M 243.97900,540.86798 C 244.02398,543.69258 242.76360,546.43815 240.76469,548.40449 C 238.27527,550.89277 235.01791,552.47534 231.69762,553.53261 C 231.25590,553.77182 230.58970,553.45643 231.28550,553.13144 C 232.62346,552.52289 234.01319,552.00050 235.24564,551.18080 C 237.96799,549.49750 240.26523,546.84674 240.82279,543.61854 C 241.14771,541.65352 241.05724,539.60795 240.56484,537.67852 C 240.20352,536.25993 239.22033,534.79550 237.66352,534.58587 C 236.25068,534.36961 234.74885,534.85905 233.74057,535.88093 C 233.47541,536.14967 232.95916,536.89403 233.04435,537.74747 C 233.64637,537.27468 233.60528,537.32732 234.09900,537.10717 C 235.23573,536.60031 236.74349,537.32105 237.02700,538.57272 C 237.32909,539.72295 237.09551,541.18638 235.96036,541.79960 C 234.77512,542.44413 233.02612,542.17738 232.36450,540.90866 C 231.26916,538.95418 231.87147,536.28193 233.64202,534.92571 C 235.44514,533.42924 238.07609,533.37089 240.19963,534.13862 C 242.38419,534.95111 243.68629,537.21483 243.89691,539.45694 C 243.95419,539.92492 243.97896,540.39668 243.97900,540.86798 z", evenOdd: false, translateX: -230.948, translateY: -533.656574644)
        ]
    )

    static let flag16thDown = MusicGlyph(
        name: "flag16thDown",
        viewportWidth: 291.0,
        viewportHeight: 821.01,
        subPaths: [
            VectorSubPath(pathData: "M240 26.01C246 58.01 249 92.01 249 125.01C249 178.01 240 231.01 217 279.01C148 419.01 67 422.01 5 424.01H0V811.01C0 816.01 7 821.01 17 821.01C24 821.01 35 819.01 37 808.01C61 654.01 258 611.01 282 454.01C284 443.01 285 431.01 285 418.01C285 357.01 263 297.01 260 291.01C259 289.01 259 287.01 259 284.01C259 280.01 260 278.01 260 275.01C282 229.01 291 175.01 291 121.01C291 87.01 287 53.01 281 22.01C276 -0.99 269 0.01 257 0.01C245 1.01 237 9.01 240 26.01ZM226 356.01C231 356.01 238 359.01 239 363.01C244 370.01 244 380.01 246 388.01C247 395.01 247 402.01 247 408.01C247 441.01 238 471.01 220 497.01C187 546.01 123 602.01 62 602.01H54C46 602.01 40 597.01 40 592.01C40 591.01 40 590.01 41 589.01C62 507.01 118 484.01 165 429.01C186 406.01 203 386.01 219 360.01C221 357.01 223 356.01 226 356.01Z", evenOdd: false, translateX: 0.0, translateY: 0.0)
        ]
    )

    static let flag16thUp = MusicGlyph(
        name: "flag16thUp",
        viewportWidth: 279.0,
        viewportHeight: 815.0,
        subPaths: [
            VectorSubPath(pathData: "M272 798C276 793 279 736 279 688V666C279 624 268 583 250 546C250 543 249 541 249 537C249 535 249 533 250 530C253 524 275 464 275 403C275 390 274 379 272 367C262 299 236 271 164 193C110 135 54 119 37 13C35 2 23 0 17 0C11 0 0 3 0 10V398H5C67 400 138 402 207 542C230 590 239 639 239 691C239 720 236 750 231 780C230 784 230 786 230 789C230 803 237 811 244 813C247 814 249 815 252 815C259 815 266 811 272 798ZM209 461C193 436 176 416 155 392C108 338 62 314 41 232C40 231 40 230 40 229C40 225 46 219 54 219H62C123 219 177 275 210 324C228 350 237 381 237 413C237 420 237 426 236 433C234 441 234 451 229 459C228 462 221 465 216 465C213 465 211 464 209 461Z", evenOdd: false, translateX: 0.0, translateY: 0.0)
        ]
    )

    static let flag32ndDown = MusicGlyph(
        name: "flag32ndDown",
        viewportWidth: 273.0,
        viewportHeight: 984.0,
        subPaths: [
            VectorSubPath(pathData: "M273 136C273 86 256 23 252 16C245 4 238 0 231 0C229 0 227 0 225 1C218 4 211 14 211 27C211 29 212 31 212 34C220 79 232 110 232 144C232 172 224 201 201 242C125 378 61 380 0 382V971C0 980 6 984 14 984C24 984 32 973 33 964C50 860 107 844 159 787C229 711 253 683 264 619C266 610 266 600 266 590C266 547 253 503 244 476C254 458 260 438 264 414C266 401 267 388 267 375C267 323 251 280 247 270C247 267 244 264 244 261C244 259 245 257 247 254L251 247C264 222 269 211 273 147ZM39 544C60 464 106 442 151 389C171 366 187 347 203 322C205 319 208 318 211 318C216 318 222 321 223 324C226 331 226 339 228 347C229 355 230 364 230 372C230 402 220 431 203 456C172 504 119 557 57 557H52C43 557 39 549 39 544ZM229 569C230 576 232 582 232 590C232 603 228 619 216 640C159 736 98 762 41 762C39 761 39 760 39 759C56 655 107 639 159 582C183 556 201 536 215 518C221 537 226 558 229 569Z", evenOdd: false, translateX: 0.0, translateY: 0.0)
        ]
    )

    static let flag32ndUp = MusicGlyph(
        name: "flag32ndUp",
        viewportWidth: 261.0,
        viewportHeight: 961.0,
        subPaths: [
            VectorSubPath(pathData: "M260 822C258 783 249 745 234 709C233 707 233 705 233 702C233 700 233 698 234 696C236 689 257 634 257 577C257 565 256 554 254 542C250 519 244 501 236 484C245 458 256 417 256 378C256 368 256 359 254 350C243 289 220 262 153 189C103 135 49 119 32 19C31 10 24 0 14 0C8 0 0 5 0 12V572H5C63 574 129 576 193 706C215 750 224 795 224 843C224 871 221 899 216 928C216 931 215 933 215 935C215 947 221 956 228 959C230 960 232 961 234 961C240 961 247 956 254 945C257 939 261 893 261 850C261 840 260 831 260 822ZM208 330C219 350 223 365 223 378C223 386 221 392 220 399C218 409 213 426 208 443C194 425 176 406 153 381C104 327 55 310 39 213C94 213 153 237 208 330ZM219 605C217 613 217 621 214 628C213 631 208 634 203 634C200 634 197 633 196 630C181 608 167 591 150 571L145 566C102 515 61 493 39 420C37 413 42 404 51 404C114 404 165 455 196 501C212 525 221 552 221 581C221 589 220 597 219 605Z", evenOdd: false, translateX: 0.0, translateY: 0.0)
        ]
    )

    static let flag8thDown = MusicGlyph(
        name: "flag8thDown",
        viewportWidth: 306.0,
        viewportHeight: 822.0,
        subPaths: [
            VectorSubPath(pathData: "M240 48C254 90 261 140 261 185C261 244 236 328 221 362C184 446 134 527 0 572V807C0 817 8 822 16 822C25 822 38 816 40 800C57 705 131 618 182 539C245 440 306 321 306 196C306 118 286 47 278 15C275 4 269 0 262 0C250 0 237 12 237 31C237 36 238 42 240 48Z", evenOdd: false, translateX: 0.0, translateY: 0.0)
        ]
    )

    static let flag8thUp = MusicGlyph(
        name: "flag8thUp",
        viewportWidth: 264.0,
        viewportHeight: 819.0,
        subPaths: [
            VectorSubPath(pathData: "M238 799C238 799 264 704 264 626C264 501 212 383 149 283C98 204 56 118 40 22C37 6 29 0 19 0C8 0 0 3 0 15V254C66 266 161 402 197 487C212 521 221 578 221 637C221 682 214 729 197 774C195 780 194 785 194 789C194 805 204 814 210 818C211 819 213 819 215 819C222 819 234 813 238 799Z", evenOdd: false, translateX: 0.0, translateY: 0.0)
        ]
    )

    static let flat = MusicGlyph(
        name: "flat",
        viewportWidth: 6.0,
        viewportHeight: 13.0,
        subPaths: [
            VectorSubPath(pathData: "M 98.166,443.657 C 98.166,444.232 97.950425,444.78273 97.359,445.52188 C 96.732435,446.30494 96.205,446.75313 95.51,447.28013 L 95.51,443.848 C 95.668,443.449 95.901,443.126 96.21,442.878 C 96.518,442.631 96.83,442.507 97.146,442.507 C 97.668,442.507 97.999,442.803 98.142,443.393 C 98.158,443.441 98.166,443.529 98.166,443.657 z M 98.091,441.257 C 97.66,441.257 97.222,441.376 96.776,441.615 C 96.33,441.853 95.908,442.172 95.51,442.569 L 95.51,435.29733 L 94.947,435.29733 L 94.947,447.75213 C 94.947,448.10413 95.043,448.28013 95.235,448.28013 C 95.346,448.28013 95.483913,448.18713 95.69,448.06413 C 96.27334,447.71598 96.636935,447.48332 97.032,447.23788 C 97.482617,446.95792 97.99,446.631 98.661,445.991 C 99.124,445.526 99.459,445.057 99.667,444.585 C 99.874,444.112 99.978,443.644 99.978,443.179 C 99.978,442.491 99.795,442.002 99.429,441.713 C 99.015,441.409 98.568,441.257 98.091,441.257 z", evenOdd: false, translateX: -94.947, translateY: -435.28013)
        ]
    )

    static let halfNote = MusicGlyph(
        name: "halfNote",
        viewportWidth: 295.0,
        viewportHeight: 250.0,
        subPaths: [
            VectorSubPath(pathData: "M97 250C262 250 295 116 295 83C295 32 254 0 196 0C47 0 0 115 0 167C0 220 42 250 97 250ZM173 171C128 201 97 212 75 212C54 212 42 201 35 189C32 183 29 176 29 169C29 147 51 120 120 80C170 51 201 41 221 41C240 41 251 50 258 62C261 68 264 74 264 81C264 101 243 125 173 171Z", evenOdd: true, translateX: 0.0, translateY: 0.0)
        ]
    )

    static let natural = MusicGlyph(
        name: "natural",
        viewportWidth: 10.0,
        viewportHeight: 38.0,
        subPaths: [
            VectorSubPath(pathData: "M 233.072,24.112 V 51.52 h -1.248 V 41.248 l -6.672,1.728 V 15.232 h 1.2 v 10.704 l 6.72,-1.824 z m -6.72,6.432 v 7.536 l 5.472,-1.44 v -7.536 l -5.472,1.44 z", evenOdd: true, translateX: -224.1, translateY: -14.5)
        ]
    )

    static let quarterNote = MusicGlyph(
        name: "quarterNote",
        viewportWidth: 295.0,
        viewportHeight: 250.0,
        subPaths: [
            VectorSubPath(pathData: "M97 250C186 250 295 168 295 83C295 32 255 0 198 0C88 0 0 81 0 167C0 219 43 250 97 250Z", evenOdd: false, translateX: 0.0, translateY: 0.0)
        ]
    )

    static let restEighth = MusicGlyph(
        name: "restEighth",
        viewportWidth: 247.0,
        viewportHeight: 425.0,
        subPaths: [
            VectorSubPath(pathData: "M134 67C134 30 104 0 67 0C30 0 0 30 0 67C0 88 12 106 27 118C36 124 45 129 55 131C63 133 72 135 81 135C95 135 109 132 120 128C134 124 143 120 156 113C158 112 160 112 161 112C165 112 166 116 166 121C166 124 166 128 165 132C162 147 90 346 72 412C72 424 95 425 101 425C112 425 126 423 136 415C139 413 237 62 237 62C241 44 246 28 247 23C247 13 237 8 235 7C233 7 230 7 224 11C217 17 167 77 134 77Z", evenOdd: false, translateX: 0.0, translateY: 0.0)
        ]
    )

    static let restHalf = MusicGlyph(
        name: "restHalf",
        viewportWidth: 282.0,
        viewportHeight: 144.0,
        subPaths: [
            VectorSubPath(pathData: "M282 118V26C282 11 270 0 256 0H26C11 0 0 11 0 26V118C0 132 11 144 26 144H256C270 144 282 132 282 118Z", evenOdd: false, translateX: 0.0, translateY: 0.0)
        ]
    )

    static let restQuarter = MusicGlyph(
        name: "restQuarter",
        viewportWidth: 269.0,
        viewportHeight: 748.0,
        subPaths: [
            VectorSubPath(pathData: "M77 411C93 431 107 450 120 471C122 475 126 483 126 485C126 486 126 488 125 489C123 493 119 494 114 494C110 494 102 492 98 491C93 491 87 488 82 488C39 488 0 531 0 584C0 634 43 683 116 739C124 745 134 748 142 748C149 748 156 746 157 742C158 739 159 737 159 735C159 726 151 718 143 711C130 711 119 684 117 675C114 667 113 658 113 649C113 618 128 583 160 577C165 576 170 576 176 576C205 576 238 587 254 593C255 593 256 594 257 594C260 595 262 595 264 595C267 595 269 594 269 591C269 579 243 546 232 534C194 488 163 451 163 395C163 391 164 386 164 382C168 324 204 276 230 235C233 230 234 225 234 220C234 210 230 201 230 201C230 201 82 25 65 8C60 3 53 0 47 0C37 0 27 7 27 21C27 26 28 31 31 37C35 48 92 99 92 171C92 208 77 251 32 298C22 308 18 319 18 327C18 341 28 351 28 351Z", evenOdd: false, translateX: 0.0, translateY: 0.0)
        ]
    )

    static let restSixteenth = MusicGlyph(
        name: "restSixteenth",
        viewportWidth: 320.0,
        viewportHeight: 679.0,
        subPaths: [
            VectorSubPath(pathData: "M208 68C208 30 178 0 140 0C103 0 72 30 72 68C72 88 84 107 100 119C108 125 118 130 128 133C135 135 143 136 152 136C166 136 182 133 194 129C208 125 217 121 230 114C233 113 235 112 237 112C240 112 242 114 242 119C242 122 241 127 239 134C237 142 193 280 184 299C176 318 149 330 135 330C136 326 136 323 136 320C136 282 105 252 68 252C30 252 0 282 0 320C0 340 12 359 28 371C36 377 45 382 55 385C63 387 71 388 80 388C94 388 110 385 122 381C136 377 142 374 155 367C157 367 159 369 159 372C159 373 158 374 158 375L63 658C63 659 62 660 62 661C62 669 71 679 93 679C122 679 127 667 131 656L247 275C273 190 292 123 292 123C292 123 317 35 319 22C319 20 320 19 320 18C320 12 312 8 310 7C305 7 302 9 299 11C292 17 242 77 208 78Z", evenOdd: false, translateX: 0.0, translateY: 0.0)
        ]
    )

    static let restThirtySecond = MusicGlyph(
        name: "restThirtySecond",
        viewportWidth: 363.0,
        viewportHeight: 926.0,
        subPaths: [
            VectorSubPath(pathData: "M353 7C348 7 345 9 342 11C335 16 285 77 251 77V68C251 30 221 0 183 0C146 0 115 30 115 68C115 88 127 106 143 118C151 125 161 129 171 132C179 134 187 136 197 136C211 136 226 133 238 129C252 124 260 121 273 114C274 113 276 113 277 113C284 113 288 123 288 129C288 130 287 132 287 133L248 293C243 309 210 329 194 329C195 326 195 323 195 320C195 282 164 252 127 252C89 252 59 282 59 320C59 340 71 358 87 370C95 377 104 381 114 384C122 386 131 388 141 388C155 388 170 385 181 381C195 376 203 373 216 366C217 365 218 365 219 365C224 365 226 373 226 378L186 542C181 563 150 576 135 577C136 573 136 570 136 567C136 529 106 499 68 499C31 499 0 529 0 567C0 587 12 606 28 618C36 624 46 629 56 632C63 634 71 635 80 635C94 635 110 632 122 628C136 624 145 620 158 613C159 612 160 612 161 612C164 612 167 615 167 618C167 622 98 897 96 904C95 906 95 908 95 910C95 918 101 926 122 926C154 926 157 916 161 905C164 893 336 123 336 123C336 123 360 34 362 22C362 20 363 19 363 18C363 9 355 7 353 7Z", evenOdd: false, translateX: 0.0, translateY: 0.0)
        ]
    )

    static let restWhole = MusicGlyph(
        name: "restWhole",
        viewportWidth: 282.0,
        viewportHeight: 144.0,
        subPaths: [
            VectorSubPath(pathData: "M282 118V26C282 11 270 0 256 0H26C11 0 0 11 0 26V118C0 132 11 144 26 144H256C270 144 282 132 282 118Z", evenOdd: false, translateX: 0.0, translateY: 0.0)
        ]
    )

    static let sharp = MusicGlyph(
        name: "sharp",
        viewportWidth: 6.0,
        viewportHeight: 19.0,
        subPaths: [
            VectorSubPath(pathData: "M 86.102000,447.45700 L 86.102000,442.75300 L 88.102000,442.20100 L 88.102000,446.88100 L 86.102000,447.45700 z M 90.040000,446.31900 L 88.665000,446.71300 L 88.665000,442.03300 L 90.040000,441.64900 L 90.040000,439.70500 L 88.665000,440.08900 L 88.665000,435.30723 L 88.102000,435.30723 L 88.102000,440.23400 L 86.102000,440.80900 L 86.102000,436.15923 L 85.571000,436.15923 L 85.571000,440.98600 L 84.196000,441.37100 L 84.196000,443.31900 L 85.571000,442.93500 L 85.571000,447.60600 L 84.196000,447.98900 L 84.196000,449.92900 L 85.571000,449.54500 L 85.571000,454.29977 L 86.102000,454.29977 L 86.102000,449.37500 L 88.102000,448.82500 L 88.102000,453.45077 L 88.665000,453.45077 L 88.665000,448.65100 L 90.040000,448.26600 L 90.040000,446.31900 z", evenOdd: false, translateX: -84.196, translateY: -435.303)
        ]
    )

    static let trebleClef = MusicGlyph(
        name: "trebleClef",
        viewportWidth: 15.186,
        viewportHeight: 40.768,
        subPaths: [
            VectorSubPath(pathData: "m12.049 3.5296c0.305 3.1263-2.019 5.6563-4.0772 7.7014-0.9349 0.897-0.155 0.148-0.6437 0.594-0.1022-0.479-0.2986-1.731-0.2802-2.11 0.1304-2.6939 2.3198-6.5875 4.2381-8.0236 0.309 0.5767 0.563 0.6231 0.763 1.8382zm0.651 16.142c-1.232-0.906-2.85-1.144-4.3336-0.885-0.1913-1.255-0.3827-2.51-0.574-3.764 2.3506-2.329 4.9066-5.0322 5.0406-8.5394 0.059-2.232-0.276-4.6714-1.678-6.4836-1.7004 0.12823-2.8995 2.156-3.8019 3.4165-1.4889 2.6705-1.1414 5.9169-0.57 8.7965-0.8094 0.952-1.9296 1.743-2.7274 2.734-2.3561 2.308-4.4085 5.43-4.0046 8.878 0.18332 3.334 2.5894 6.434 5.8702 7.227 1.2457 0.315 2.5639 0.346 3.8241 0.099 0.2199 2.25 1.0266 4.629 0.0925 6.813-0.7007 1.598-2.7875 3.004-4.3325 2.192-0.5994-0.316-0.1137-0.051-0.478-0.252 1.0698-0.257 1.9996-1.036 2.26-1.565 0.8378-1.464-0.3998-3.639-2.1554-3.358-2.262 0.046-3.1904 3.14-1.7356 4.685 1.3468 1.52 3.833 1.312 5.4301 0.318 1.8125-1.18 2.0395-3.544 1.8325-5.562-0.07-0.678-0.403-2.67-0.444-3.387 0.697-0.249 0.209-0.059 1.193-0.449 2.66-1.053 4.357-4.259 3.594-7.122-0.318-1.469-1.044-2.914-2.302-3.792zm0.561 5.757c0.214 1.991-1.053 4.321-3.079 4.96-0.136-0.795-0.172-1.011-0.2626-1.475-0.4822-2.46-0.744-4.987-1.116-7.481 1.6246-0.168 3.4576 0.543 4.0226 2.184 0.244 0.577 0.343 1.197 0.435 1.812zm-5.1486 5.196c-2.5441 0.141-4.9995-1.595-5.6343-4.081-0.749-2.153-0.5283-4.63 0.8207-6.504 1.1151-1.702 2.6065-3.105 4.0286-4.543 0.183 1.127 0.366 2.254 0.549 3.382-2.9906 0.782-5.0046 4.725-3.215 7.451 0.5324 0.764 1.9765 2.223 2.7655 1.634-1.102-0.683-2.0033-1.859-1.8095-3.227-0.0821-1.282 1.3699-2.911 2.6513-3.198 0.4384 2.869 0.9413 6.073 1.3797 8.943-0.5054 0.1-1.0211 0.143-1.536 0.143z", evenOdd: false, translateX: 0.0, translateY: 0.0)
        ]
    )

    static let wholeNote = MusicGlyph(
        name: "wholeNote",
        viewportWidth: 422.0,
        viewportHeight: 250.0,
        subPaths: [
            VectorSubPath(pathData: "M216 0C83 0 0 55 0 123C0 190 57 250 206 250C370 250 422 193 422 123C422 52 309 0 216 0ZM111 62C122 27 159 22 190 22C259 22 314 96 314 156C314 163 313 169 312 175C307 200 293 217 268 223C258 226 247 227 237 227C228 227 220 226 211 223C194 218 178 209 164 197C156 190 149 183 143 175C123 152 108 118 108 86C108 78 109 70 111 62Z", evenOdd: true, translateX: 0.0, translateY: 0.0)
        ]
    )

    static let all: [MusicGlyph] = [
        bassClef, flag16thDown, flag16thUp, flag32ndDown, flag32ndUp, flag8thDown, flag8thUp, flat, halfNote, natural, quarterNote, restEighth, restHalf, restQuarter, restSixteenth, restThirtySecond, restWhole, sharp, trebleClef, wholeNote
    ]
}

/// Pure-Swift SVG path parser supporting M/m, L/l, H/h, V/v, C/c, S/s, Q/q, T/t, A/a, Z/z.
/// Converts Android vector drawable pathData directly into CGPath.
enum SvgPathParser {
    static func parse(_ raw: String, translateX: CGFloat = 0, translateY: CGFloat = 0) -> CGPath {
        let path = CGMutablePath()
        let chars = Array(raw.utf8)
        let n = chars.count
        var i = 0

        var cmd: UInt8 = 0
        var curX: Double = 0
        var curY: Double = 0
        var startX: Double = 0
        var startY: Double = 0
        var lastCtrlX: Double = 0
        var lastCtrlY: Double = 0
        var lastCmd: UInt8 = 0

        func isWS(_ c: UInt8) -> Bool {
            c == 32 || c == 9 || c == 10 || c == 13 || c == 44 // space, tab, lf, cr, comma
        }
        func isLetter(_ c: UInt8) -> Bool {
            (c >= 65 && c <= 90) || (c >= 97 && c <= 122)
        }
        func skipWS() {
            while i < n && isWS(chars[i]) { i += 1 }
        }
        func readNumber() -> Double? {
            skipWS()
            if i >= n { return nil }
            let start = i
            if chars[i] == 45 || chars[i] == 43 { i += 1 } // - or +
            var hasDigit = false
            while i < n && chars[i] >= 48 && chars[i] <= 57 {
                hasDigit = true
                i += 1
            }
            if i < n && chars[i] == 46 { // .
                i += 1
                while i < n && chars[i] >= 48 && chars[i] <= 57 {
                    hasDigit = true
                    i += 1
                }
            }
            if !hasDigit {
                i = start
                return nil
            }
            if i < n && (chars[i] == 101 || chars[i] == 69) { // e or E
                let expStart = i
                i += 1
                if i < n && (chars[i] == 45 || chars[i] == 43) { i += 1 }
                var expDigits = false
                while i < n && chars[i] >= 48 && chars[i] <= 57 {
                    expDigits = true
                    i += 1
                }
                if !expDigits { i = expStart }
            }
            let slice = chars[start..<i]
            return String(bytes: slice, encoding: .utf8).flatMap(Double.init)
        }
        func readFlag() -> Double? {
            skipWS()
            if i >= n { return nil }
            if chars[i] == 48 { i += 1; return 0 }
            if chars[i] == 49 { i += 1; return 1 }
            return readNumber()
        }

        while i < n {
            skipWS()
            if i >= n { break }
            if isLetter(chars[i]) {
                cmd = chars[i]
                i += 1
            } else if cmd == 0 {
                break
            }

            switch cmd {
            case 77, 109: // M, m
                let rel = (cmd == 109)
                var first = true
                while let x = readNumber(), let y = readNumber() {
                    let nx = rel ? curX + x : x
                    let ny = rel ? curY + y : y
                    if first {
                        path.move(to: CGPoint(x: nx, y: ny))
                        startX = nx
                        startY = ny
                        first = false
                        // Subsequent coordinate pairs are implicit lineTo
                        cmd = rel ? 108 : 76
                    } else {
                        path.addLine(to: CGPoint(x: nx, y: ny))
                    }
                    curX = nx
                    curY = ny
                    lastCtrlX = curX
                    lastCtrlY = curY
                }
                lastCmd = cmd

            case 76, 108: // L, l
                let rel = (cmd == 108)
                while let x = readNumber(), let y = readNumber() {
                    let nx = rel ? curX + x : x
                    let ny = rel ? curY + y : y
                    path.addLine(to: CGPoint(x: nx, y: ny))
                    curX = nx
                    curY = ny
                }
                lastCtrlX = curX
                lastCtrlY = curY
                lastCmd = cmd

            case 72, 104: // H, h
                let rel = (cmd == 104)
                while let x = readNumber() {
                    let nx = rel ? curX + x : x
                    path.addLine(to: CGPoint(x: nx, y: curY))
                    curX = nx
                }
                lastCtrlX = curX
                lastCtrlY = curY
                lastCmd = cmd

            case 86, 118: // V, v
                let rel = (cmd == 118)
                while let y = readNumber() {
                    let ny = rel ? curY + y : y
                    path.addLine(to: CGPoint(x: curX, y: ny))
                    curY = ny
                }
                lastCtrlX = curX
                lastCtrlY = curY
                lastCmd = cmd

            case 67, 99: // C, c
                let rel = (cmd == 99)
                while let x1 = readNumber(), let y1 = readNumber(),
                      let x2 = readNumber(), let y2 = readNumber(),
                      let x = readNumber(), let y = readNumber() {
                    let c1x = rel ? curX + x1 : x1
                    let c1y = rel ? curY + y1 : y1
                    let c2x = rel ? curX + x2 : x2
                    let c2y = rel ? curY + y2 : y2
                    let nx = rel ? curX + x : x
                    let ny = rel ? curY + y : y
                    path.addCurve(to: CGPoint(x: nx, y: ny),
                                  control1: CGPoint(x: c1x, y: c1y),
                                  control2: CGPoint(x: c2x, y: c2y))
                    lastCtrlX = c2x
                    lastCtrlY = c2y
                    curX = nx
                    curY = ny
                }
                lastCmd = cmd

            case 83, 115: // S, s
                let rel = (cmd == 115)
                while let x2 = readNumber(), let y2 = readNumber(),
                      let x = readNumber(), let y = readNumber() {
                    let isPrevCubic = (lastCmd == 67 || lastCmd == 99 || lastCmd == 83 || lastCmd == 115)
                    let c1x = isPrevCubic ? 2 * curX - lastCtrlX : curX
                    let c1y = isPrevCubic ? 2 * curY - lastCtrlY : curY
                    let c2x = rel ? curX + x2 : x2
                    let c2y = rel ? curY + y2 : y2
                    let nx = rel ? curX + x : x
                    let ny = rel ? curY + y : y
                    path.addCurve(to: CGPoint(x: nx, y: ny),
                                  control1: CGPoint(x: c1x, y: c1y),
                                  control2: CGPoint(x: c2x, y: c2y))
                    lastCtrlX = c2x
                    lastCtrlY = c2y
                    curX = nx
                    curY = ny
                    lastCmd = cmd
                }
                lastCmd = cmd

            case 81, 113: // Q, q
                let rel = (cmd == 113)
                while let x1 = readNumber(), let y1 = readNumber(),
                      let x = readNumber(), let y = readNumber() {
                    let c1x = rel ? curX + x1 : x1
                    let c1y = rel ? curY + y1 : y1
                    let nx = rel ? curX + x : x
                    let ny = rel ? curY + y : y
                    path.addQuadCurve(to: CGPoint(x: nx, y: ny),
                                      control: CGPoint(x: c1x, y: c1y))
                    lastCtrlX = c1x
                    lastCtrlY = c1y
                    curX = nx
                    curY = ny
                }
                lastCmd = cmd

            case 84, 116: // T, t
                let rel = (cmd == 116)
                while let x = readNumber(), let y = readNumber() {
                    let isPrevQuad = (lastCmd == 81 || lastCmd == 113 || lastCmd == 84 || lastCmd == 116)
                    let c1x = isPrevQuad ? 2 * curX - lastCtrlX : curX
                    let c1y = isPrevQuad ? 2 * curY - lastCtrlY : curY
                    let nx = rel ? curX + x : x
                    let ny = rel ? curY + y : y
                    path.addQuadCurve(to: CGPoint(x: nx, y: ny),
                                      control: CGPoint(x: c1x, y: c1y))
                    lastCtrlX = c1x
                    lastCtrlY = c1y
                    curX = nx
                    curY = ny
                    lastCmd = cmd
                }
                lastCmd = cmd

            case 65, 97: // A, a
                let rel = (cmd == 97)
                while let rx = readNumber(), let ry = readNumber(),
                      let rot = readNumber(),
                      let largeArc = readFlag(), let sweep = readFlag(),
                      let x = readNumber(), let y = readNumber() {
                    let nx = rel ? curX + x : x
                    let ny = rel ? curY + y : y
                    addSvgArc(to: path, x0: curX, y0: curY, x1: nx, y1: ny,
                              rx: abs(rx), ry: abs(ry), xAxisRotationDeg: rot,
                              largeArcFlag: largeArc != 0, sweepFlag: sweep != 0)
                    curX = nx
                    curY = ny
                }
                lastCtrlX = curX
                lastCtrlY = curY
                lastCmd = cmd

            case 90, 122: // Z, z
                path.closeSubpath()
                curX = startX
                curY = startY
                lastCtrlX = curX
                lastCtrlY = curY
                lastCmd = cmd
                cmd = 0

            default:
                cmd = 0
            }
        }

        if translateX != 0 || translateY != 0 {
            var transform = CGAffineTransform(translationX: translateX, y: translateY)
            if let shifted = path.copy(using: &transform) {
                return shifted
            }
        }
        return path
    }

    private static func addSvgArc(
        to path: CGMutablePath,
        x0: Double, y0: Double,
        x1: Double, y1: Double,
        rx rawRx: Double, ry rawRy: Double,
        xAxisRotationDeg: Double,
        largeArcFlag: Bool,
        sweepFlag: Bool
    ) {
        if x0 == x1 && y0 == y1 { return }
        if rawRx == 0 || rawRy == 0 {
            path.addLine(to: CGPoint(x: x1, y: y1))
            return
        }
        var rx = rawRx
        var ry = rawRy
        let phi = xAxisRotationDeg * .pi / 180.0
        let cosPhi = cos(phi)
        let sinPhi = sin(phi)

        let dx2 = (x0 - x1) / 2.0
        let dy2 = (y0 - y1) / 2.0
        let x1p = cosPhi * dx2 + sinPhi * dy2
        let y1p = -sinPhi * dx2 + cosPhi * dy2

        let lambda = (x1p * x1p) / (rx * rx) + (y1p * y1p) / (ry * ry)
        if lambda > 1.0 {
            let s = sqrt(lambda)
            rx *= s
            ry *= s
        }

        let rx2 = rx * rx
        let ry2 = ry * ry
        let x1p2 = x1p * x1p
        let y1p2 = y1p * y1p
        let num = max(0.0, rx2 * ry2 - rx2 * y1p2 - ry2 * x1p2)
        let den = max(1e-12, rx2 * y1p2 + ry2 * x1p2)
        let coef = (largeArcFlag == sweepFlag ? -1.0 : 1.0) * sqrt(num / den)
        let cxp = coef * (rx * y1p / ry)
        let cyp = coef * (-ry * x1p / rx)

        let cx = cosPhi * cxp - sinPhi * cyp + (x0 + x1) / 2.0
        let cy = sinPhi * cxp + cosPhi * cyp + (y0 + y1) / 2.0

        func vecAngle(_ ux: Double, _ uy: Double, _ vx: Double, _ vy: Double) -> Double {
            let dot = ux * vx + uy * vy
            let len = sqrt((ux * ux + uy * uy) * (vx * vx + vy * vy))
            let a = acos(max(-1.0, min(1.0, dot / max(1e-12, len))))
            return (ux * vy - uy * vx) < 0 ? -a : a
        }

        let theta1 = vecAngle(1, 0, (x1p - cxp) / rx, (y1p - cyp) / ry)
        var dTheta = vecAngle((x1p - cxp) / rx, (y1p - cyp) / ry, (-x1p - cxp) / rx, (-y1p - cyp) / ry)
        if !sweepFlag && dTheta > 0 { dTheta -= 2.0 * .pi }
        if sweepFlag && dTheta < 0 { dTheta += 2.0 * .pi }

        let segments = max(1, Int(ceil(abs(dTheta) / (.pi / 2.0))))
        let segAngle = dTheta / Double(segments)
        let alpha = (4.0 / 3.0) * tan(segAngle / 4.0)

        for s in 0..<segments {
            let t1 = theta1 + Double(s) * segAngle
            let t2 = t1 + segAngle
            let ct1 = cos(t1), st1 = sin(t1)
            let ct2 = cos(t2), st2 = sin(t2)

            let e1x = rx * ct1, e1y = ry * st1
            let e2x = rx * ct2, e2y = ry * st2
            let d1x = -rx * st1, d1y = ry * ct1
            let d2x = -rx * st2, d2y = ry * ct2

            let p1x = e1x + alpha * d1x, p1y = e1y + alpha * d1y
            let p2x = e2x - alpha * d2x, p2y = e2y - alpha * d2y

            func mapPt(_ px: Double, _ py: Double) -> CGPoint {
                CGPoint(x: cosPhi * px - sinPhi * py + cx,
                        y: sinPhi * px + cosPhi * py + cy)
            }
            path.addCurve(to: mapPt(e2x, e2y), control1: mapPt(p1x, p1y), control2: mapPt(p2x, p2y))
        }
    }
}

// MARK: - Shared SMuFL Drawing & Tie Chain Helpers (1:1 port of MusicGlyphPainters.kt)

enum MusicNotationDrawing {
    static func drawNotehead(
        ctx: CGContext,
        noteType: NoteDurationType,
        centerX: CGFloat,
        centerY: CGFloat,
        lineGap: CGFloat,
        color: CGColor
    ) {
        let u = lineGap / MuzykMusicMetrics.smuflUnitsPerLineGap
        let glyph: MusicGlyph
        let w: CGFloat
        let h: CGFloat = 250.0 * u
        switch noteType {
        case .whole:
            glyph = MusicGlyphs.wholeNote
            w = 422.0 * u
        case .half:
            glyph = MusicGlyphs.halfNote
            w = 295.0 * u
        default:
            glyph = MusicGlyphs.quarterNote
            w = 295.0 * u
        }
        glyph.draw(in: ctx, rect: CGRect(x: centerX - w / 2.0, y: centerY - h / 2.0, width: w, height: h), color: color)
    }

    static func drawRest(
        ctx: CGContext,
        noteType: NoteDurationType,
        dotted: Bool,
        x: CGFloat,
        middleLineY: CGFloat,
        fourthLineY: CGFloat,
        lineGap: CGFloat,
        color: CGColor
    ) {
        let u = lineGap / MuzykMusicMetrics.smuflUnitsPerLineGap
        let glyph: MusicGlyph
        let w: CGFloat
        let h: CGFloat
        let topY: CGFloat
        switch noteType {
        case .whole:
            glyph = MusicGlyphs.restWhole
            w = 282.0 * u; h = 144.0 * u; topY = fourthLineY - 9.0 * u
        case .half:
            glyph = MusicGlyphs.restHalf
            w = 282.0 * u; h = 144.0 * u; topY = middleLineY - 142.0 * u
        case .quarter:
            glyph = MusicGlyphs.restQuarter
            w = 269.0 * u; h = 748.0 * u; topY = middleLineY - 373.0 * u
        case .eighth:
            glyph = MusicGlyphs.restEighth
            w = 247.0 * u; h = 425.0 * u; topY = middleLineY - 174.0 * u
        case .sixteenth:
            glyph = MusicGlyphs.restSixteenth
            w = 320.0 * u; h = 679.0 * u; topY = middleLineY - 179.0 * u
        case .thirtySecond:
            glyph = MusicGlyphs.restThirtySecond
            w = 363.0 * u; h = 926.0 * u; topY = middleLineY - 426.0 * u
        }
        glyph.draw(in: ctx, rect: CGRect(x: x - w / 2.0, y: topY, width: w, height: h), color: color)
        if dotted {
            let r = lineGap * 0.16
            let cx = x + w * 0.5 + lineGap * 0.35
            let cy = middleLineY - lineGap * 0.48
            ctx.setFillColor(color)
            ctx.fillEllipse(in: CGRect(x: cx - r, y: cy - r, width: r * 2, height: r * 2))
        }
    }

    static func drawFlag(
        ctx: CGContext,
        stemX: CGFloat,
        tipY: CGFloat,
        stemUp: Bool,
        flagCount: Int,
        lineGap: CGFloat,
        stemWidth: CGFloat,
        color: CGColor
    ) {
        let u = lineGap / MuzykMusicMetrics.smuflUnitsPerLineGap
        let glyph: MusicGlyph
        let wUnits: CGFloat
        let hUnits: CGFloat
        let originYUnits: CGFloat

        if stemUp && flagCount == 1 {
            glyph = MusicGlyphs.flag8thUp; wUnits = 264; hUnits = 819; originYUnits = 9
        } else if !stemUp && flagCount == 1 {
            glyph = MusicGlyphs.flag8thDown; wUnits = 306; hUnits = 822; originYUnits = 808
        } else if stemUp && flagCount == 2 {
            glyph = MusicGlyphs.flag16thUp; wUnits = 279; hUnits = 815; originYUnits = 2
        } else if !stemUp && flagCount == 2 {
            glyph = MusicGlyphs.flag16thDown; wUnits = 291; hUnits = 821; originYUnits = 812
        } else if stemUp && flagCount >= 3 {
            glyph = MusicGlyphs.flag32ndUp; wUnits = 261; hUnits = 961; originYUnits = 149
        } else {
            glyph = MusicGlyphs.flag32ndDown; wUnits = 273; hUnits = 984; originYUnits = 812
        }

        let w = wUnits * u
        let h = hUnits * u
        glyph.draw(in: ctx, rect: CGRect(x: stemX - stemWidth * 0.5, y: tipY - originYUnits * u, width: w, height: h), color: color)
    }

    static func drawKeySignature(
        ctx: CGContext,
        fifths: Int,
        startX: CGFloat,
        stepX: CGFloat,
        lineGap: CGFloat,
        twoStaves: Bool,
        yForStaffPos: (Int, Int) -> CGFloat,
        color: CGColor
    ) {
        let clamped = max(-7, min(7, fifths))
        if clamped > 0 {
            let treblePos = [38, 35, 39, 36, 33, 37, 34]
            let bassPos = [24, 21, 25, 22, 19, 23, 20]
            let ah = lineGap * 2.0
            let aw = ah * (6.0 / 19.0)
            for i in 0..<clamped {
                let sx = startX + CGFloat(i) * stepX
                let ty = yForStaffPos(1, treblePos[i])
                MusicGlyphs.sharp.draw(in: ctx, rect: CGRect(x: sx - aw / 2, y: ty - ah / 2, width: aw, height: ah), color: color)
                if twoStaves {
                    let by = yForStaffPos(2, bassPos[i])
                    MusicGlyphs.sharp.draw(in: ctx, rect: CGRect(x: sx - aw / 2, y: by - ah / 2, width: aw, height: ah), color: color)
                }
            }
        } else if clamped < 0 {
            let treblePos = [34, 37, 33, 36, 32, 35, 31]
            let bassPos = [20, 23, 19, 22, 18, 21, 17]
            let ah = lineGap * 1.9
            let aw = ah * (6.0 / 13.0)
            for i in 0..<(-clamped) {
                let fx = startX + CGFloat(i) * stepX
                let ty = yForStaffPos(1, treblePos[i])
                MusicGlyphs.flat.draw(in: ctx, rect: CGRect(x: fx - aw / 2, y: ty - ah * 0.68, width: aw, height: ah), color: color)
                if twoStaves {
                    let by = yForStaffPos(2, bassPos[i])
                    MusicGlyphs.flat.draw(in: ctx, rect: CGRect(x: fx - aw / 2, y: by - ah * 0.68, width: aw, height: ah), color: color)
                }
            }
        }
    }

    static func drawAccidental(
        ctx: CGContext,
        alter: Int,
        centerX: CGFloat,
        centerY: CGFloat,
        lineGap: CGFloat,
        color: CGColor
    ) {
        if alter >= 2 {
            let ah = lineGap * 2.0; let aw = ah * (6.0 / 19.0)
            MusicGlyphs.sharp.draw(in: ctx, rect: CGRect(x: centerX - aw * 1.1, y: centerY - ah / 2, width: aw, height: ah), color: color)
            MusicGlyphs.sharp.draw(in: ctx, rect: CGRect(x: centerX + aw * 0.05, y: centerY - ah / 2, width: aw, height: ah), color: color)
        } else if alter == 1 {
            let ah = lineGap * 2.15; let aw = ah * (6.0 / 19.0)
            MusicGlyphs.sharp.draw(in: ctx, rect: CGRect(x: centerX - aw / 2, y: centerY - ah / 2, width: aw, height: ah), color: color)
        } else if alter == -1 {
            let ah = lineGap * 2.05; let aw = ah * (6.0 / 13.0)
            MusicGlyphs.flat.draw(in: ctx, rect: CGRect(x: centerX - aw / 2, y: centerY - ah * 0.68, width: aw, height: ah), color: color)
        } else if alter <= -2 {
            let ah = lineGap * 1.95; let aw = ah * (6.0 / 13.0)
            MusicGlyphs.flat.draw(in: ctx, rect: CGRect(x: centerX - aw * 1.1, y: centerY - ah * 0.68, width: aw, height: ah), color: color)
            MusicGlyphs.flat.draw(in: ctx, rect: CGRect(x: centerX + aw * 0.05, y: centerY - ah * 0.68, width: aw, height: ah), color: color)
        } else {
            let ah = lineGap * 2.1; let aw = ah * (10.0 / 38.0)
            MusicGlyphs.natural.draw(in: ctx, rect: CGRect(x: centerX - aw / 2, y: centerY - ah / 2, width: aw, height: ah), color: color)
        }
    }

    static func drawLedgerLines(
        ctx: CGContext,
        effectiveStaff: Int,
        twoStaves: Bool,
        pos: Int,
        centerX: CGFloat,
        noteW: CGFloat,
        strokeW: CGFloat,
        color: CGColor,
        yForStaffPos: (Int, Int) -> CGFloat
    ) {
        let halfW = noteW * 0.85
        let useBass = twoStaves && effectiveStaff == 2
        ctx.setStrokeColor(color)
        ctx.setLineWidth(strokeW * 1.15)
        ctx.setLineCap(.butt)
        if useBass {
            if pos >= 28 {
                var lp = 28
                while lp <= pos {
                    let ly = yForStaffPos(2, lp)
                    ctx.move(to: CGPoint(x: centerX - halfW, y: ly))
                    ctx.addLine(to: CGPoint(x: centerX + halfW, y: ly))
                    ctx.strokePath()
                    lp += 2
                }
            } else if pos <= 16 {
                var lp = 16
                while lp >= pos {
                    let ly = yForStaffPos(2, lp)
                    ctx.move(to: CGPoint(x: centerX - halfW, y: ly))
                    ctx.addLine(to: CGPoint(x: centerX + halfW, y: ly))
                    ctx.strokePath()
                    lp -= 2
                }
            }
        } else {
            if pos >= 40 {
                var lp = 40
                while lp <= pos {
                    let ly = yForStaffPos(1, lp)
                    ctx.move(to: CGPoint(x: centerX - halfW, y: ly))
                    ctx.addLine(to: CGPoint(x: centerX + halfW, y: ly))
                    ctx.strokePath()
                    lp += 2
                }
            } else if pos <= 28 {
                var lp = 28
                while lp >= pos {
                    let ly = yForStaffPos(1, lp)
                    ctx.move(to: CGPoint(x: centerX - halfW, y: ly))
                    ctx.addLine(to: CGPoint(x: centerX + halfW, y: ly))
                    ctx.strokePath()
                    lp -= 2
                }
            }
        }
    }

    static func keySigAlterMap(_ fifths: Int) -> [Character: Int] {
        let clamped = max(-7, min(7, fifths))
        let sharpOrder: [Character] = ["F", "C", "G", "D", "A", "E", "B"]
        let flatOrder: [Character] = ["B", "E", "A", "D", "G", "C", "F"]
        var map: [Character: Int] = [:]
        if clamped > 0 {
            for ch in sharpOrder.prefix(clamped) { map[ch] = 1 }
        } else if clamped < 0 {
            for ch in flatOrder.prefix(-clamped) { map[ch] = -1 }
        }
        return map
    }

    /// Maps every tied continuation note ID (`tieStop == true`) back to the root attack note ID
    /// at the head of its tie chain, including chains spanning 3+ notes and multiple barlines.
    static func buildTieChainRootMap(score: ParsedScore) -> [Int: Int] {
        struct Key: Hashable { let staff: Int; let midi: Int }
        var rootMap: [Int: Int] = [:]
        var activeRoot: [Key: Int] = [:]
        let ordered = score.allNotes.sorted {
            if $0.startBeat != $1.startBeat { return $0.startBeat < $1.startBeat }
            return $0.id < $1.id
        }
        for n in ordered where !n.isRest {
            let effStaff = score.hasTwoHands ? n.staff : 1
            let key = Key(staff: effStaff, midi: n.midi)
            if n.tieStop {
                if let rootId = activeRoot.removeValue(forKey: key) {
                    rootMap[n.id] = rootId
                    if n.tieStart {
                        activeRoot[key] = rootId
                    }
                }
            } else if n.tieStart {
                activeRoot[key] = n.id
            }
        }
        return rootMap
    }

    static func resolveNoteEvalState(
        note: ScoreNote,
        noteStates: [Int: NoteEvalState],
        tieRootMap: [Int: Int]
    ) -> NoteEvalState {
        let effectiveId = note.tieStop ? (tieRootMap[note.id] ?? note.id) : note.id
        return noteStates[effectiveId] ?? .pending
    }

    static func drawTieArc(
        ctx: CGContext,
        startX: CGFloat,
        startY: CGFloat,
        endX: CGFloat,
        endY: CGFloat,
        above: Bool,
        lineGap: CGFloat,
        strokeW: CGFloat,
        color: CGColor
    ) {
        let span = max(lineGap * 0.8, endX - startX)
        let dir: CGFloat = above ? -1.0 : 1.0
        let lift = max(lineGap * 0.65, min(lineGap * 1.6, span * 0.22)) * dir
        let yOffset = lineGap * 0.45 * dir
        let midX = (startX + endX) / 2.0
        let midY = (startY + endY) / 2.0 + yOffset

        ctx.setStrokeColor(color)
        ctx.setLineWidth(max(2.0, strokeW * 1.3))
        ctx.setLineCap(.round)
        ctx.move(to: CGPoint(x: startX, y: startY + yOffset))
        ctx.addQuadCurve(to: CGPoint(x: endX, y: endY + yOffset), control: CGPoint(x: midX, y: midY + lift))
        ctx.strokePath()
    }

    /// Draws an engraved right-half incoming tie stub curving from the left bar/viewport edge
    /// into a `tieStop` note whose starting attack is off-screen or in an exited measure.
    static func drawIncomingTieStub(
        ctx: CGContext,
        startX: CGFloat,
        endX: CGFloat,
        noteY: CGFloat,
        above: Bool,
        lineGap: CGFloat,
        strokeW: CGFloat,
        color: CGColor
    ) {
        let span = max(lineGap * 0.45, endX - startX)
        let dir: CGFloat = above ? -1.0 : 1.0
        let yOffset = lineGap * 0.45 * dir
        let lift = max(lineGap * 0.50, min(lineGap * 1.15, span * 0.34)) * dir

        ctx.setStrokeColor(color)
        ctx.setLineWidth(max(2.0, strokeW * 1.35))
        ctx.setLineCap(.round)
        ctx.move(to: CGPoint(x: startX, y: noteY + yOffset + lift * 0.55))
        ctx.addQuadCurve(
            to: CGPoint(x: endX, y: noteY + yOffset),
            control: CGPoint(x: startX + span * 0.55, y: noteY + yOffset + lift)
        )
        ctx.strokePath()
    }

    static func beamCountFor(_ noteType: NoteDurationType) -> Int {
        switch noteType {
        case .eighth: return 1
        case .sixteenth: return 2
        case .thirtySecond: return 3
        default: return 0
        }
    }
}
