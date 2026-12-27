# Pictures with and without environment (#96)

## iOS, `frames/ios.png`

Commit aa2bf70902e58c7ec0c9cb8af24343fee265d8af. iPhone 18 Pro simulator, iOS 27.2, sample app started with `--themed-sheet SURFACE THEME [--repeats-theme]`. A pixel differs if a channel differs by more than 2 of 255.
```
The tests use Cobra iPhone 18 Pro 27.2 Qualification, iOS 27.2
sheet cobra light settled True different pixels 0 
sheet material light settled True different pixels 0 
steps cobra light settled True different pixels 1000 (47, 232, 181, 368)
date cobra light settled True different pixels 0 
time cobra light settled True different pixels 0 
sheet cobra dark settled True different pixels 0 
sheet material dark settled True different pixels 0 
steps cobra dark settled True different pixels 247 (54, 234, 174, 367)
date cobra dark settled True different pixels 0 
time cobra dark settled True different pixels 0
```
Only the step sheet differs, in its glass Back button, by at most 14 of 255 in light and 12 in dark. The old way, launched again and compared with itself, differs there too. This was measured with the first commit, cff0dd3; its first picture was taken before the screen had settled, so its box is larger:
```
The tests use Cobra iPhone 18 Pro 27.2 Qualification, iOS 27.2
light the old way against itself 7270 (47, 232, 819, 2598)
light the old way against itself 880 (47, 232, 181, 368)
light the old way against itself 880 (47, 232, 181, 368)
dark the old way against itself 288 (56, 234, 172, 367)
dark the old way against itself 479 (49, 234, 179, 367)
dark the old way against itself 883 (48, 233, 180, 367)
```
The black box behind the pickers in dark is the same with an environment. It is issue #139.

## iOS while open, `frames/ios-live.png`

Pictures of the two tests in ThemedSheetUITests, same commit: text is typed, the window goes dark and light again, and the page gets another colour. No environment is passed. In the first picture the last letters are not drawn yet; the test reads "Typed" from the field after every change.

## Android, `frames/android.png`

Commit cff0dd3. The later commit changes on Android only what CobraTheme remembers about itself, not a colour. Robolectric with native graphics, SDK 36; the window of the dialog is drawn to a bitmap. same = Bitmap.sameAs, colours = distinct colours in the picture.
```
PICTURE colours=1014 date cobra light same=true 822x1136
PICTURE colours=1020 date cobra dark same=true 822x1136
PICTURE colours=1063 sheet material dark same=true 822x1782
PICTURE colours=1073 sheet material light same=true 822x1782
PICTURE colours=1377 time cobra light same=true 640x558
PICTURE colours=1402 time cobra dark same=true 640x558
PICTURE colours=951 sheet cobra dark same=true 822x1782
PICTURE colours=951 steps cobra dark same=true 822x1782
PICTURE colours=996 sheet cobra light same=true 822x1782
PICTURE colours=996 steps cobra light same=true 822x1782
```
