# Application icon

`cycrilabs-logo.png` is the CycriLabs logo, 400 × 400 px with a transparent background, as on
the [CycriLabs GitHub organization](https://github.com/CycriLabs). The icons in
`gui/src/main/resources/icons` are exported from it with ImageMagick, from the repository root:

```shell
for size in 16 32 48 64 128 256; do
  magick gui/src/icon/cycrilabs-logo.png -filter Lanczos -resize ${size}x${size} -strip \
    PNG32:gui/src/main/resources/icons/feed-and-load-$size.png
done
```

The sizes are listed in `AppIcon.SIZES` as well; change both together.
