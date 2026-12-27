# Pictures with and without environment (#96)

Commit cff0dd3e606e8d2aaea33381b174e9c44e96f216. iPhone 18 Pro simulator, iOS 27.2, sample app: '--themed-sheet SURFACE THEME [--repeats-theme]'. A pixel differs if a channel differs by more than 2 of 255.
```
The tests use Cobra iPhone 18 Pro 27.2 Qualification, iOS 27.2
sheet cobra light settled True different pixels 0 
sheet material light settled True different pixels 0 
steps cobra light settled True different pixels 1082 (46, 232, 182, 368)
date cobra light settled True different pixels 0 
time cobra light settled True different pixels 0 
sheet cobra dark settled True different pixels 0 
sheet material dark settled True different pixels 0 
steps cobra dark settled True different pixels 1474 (47, 233, 181, 367)
date cobra dark settled True different pixels 0 
time cobra dark settled True different pixels 0 
```
Only the step sheet differs, in the glass Back button (box 46..182, 232..368), by at most 18 of 255 in light and 49 in dark. The old way against itself, launched again, differs there too (the first of these pictures was taken before the screen had settled, so it differs in a larger box):
```
The tests use Cobra iPhone 18 Pro 27.2 Qualification, iOS 27.2
light the old way against itself 7270 (47, 232, 819, 2598)
light the old way against itself 880 (47, 232, 181, 368)
light the old way against itself 880 (47, 232, 181, 368)
dark the old way against itself 288 (56, 234, 172, 367)
dark the old way against itself 479 (49, 234, 179, 367)
dark the old way against itself 883 (48, 233, 180, 367)
```
Android (Robolectric, native graphics, the dialog's window drawn to a bitmap; same = Bitmap.sameAs; colours = distinct colours in the picture):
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
The black box behind the iOS pickers in dark is the same with an environment.
