/* HardSub OCR — Vulkan compute backend (see vk_classify.c). */
#ifndef HSOCR_VK_H
#define HSOCR_VK_H
#include <stdint.h>

typedef struct HsocrVk HsocrVk;

/* NULL on failure; hsocr_vk_error() says why. */
HsocrVk *hsocr_vk_create(void);
/* "device=…\nvendor=…\ntype=…\nvulkan=…\ndriverVersion=…\ndriverName=…\ndriverInfo=…" */
const char *hsocr_vk_info(HsocrVk *c);
/* params = w, h, n, ridgeRadius, brightHigh, contrastHigh, brightLow, contrastLow, invert, minRadius, 0, 0.
   out[i] = 0 / 1 (weak) / 2 (strong) for every pixel, exactly like ScanMask.classify. 1 = ok. */
int hsocr_vk_classify(HsocrVk *c, const uint8_t *luma, int w, int h, const int32_t params[12], uint8_t *out);
/* 3.0.22, the letters engine: y (w*h), u and v (w/2*h/2) planes of the area; prm = outline, fill, speck,
   tallest, largest, 0, 0, 0. argb[i] = the pixel as RoiFrame.toArgb; lab[i] = the smallest pixel index of
   its 4-connected component of pixels brighter than outline when that component is letter-sized (speck..
   largest pixels, at most tallest high), enclosed (not on the edge) and light (mean >= fill), else -1. */
int hsocr_vk_letters(HsocrVk *c, const uint8_t *y, const uint8_t *u, const uint8_t *v, int w, int h,
                     const int32_t prm[8], uint32_t *argb, int32_t *lab);
void hsocr_vk_destroy(HsocrVk *c);
const char *hsocr_vk_error(void);

#endif
