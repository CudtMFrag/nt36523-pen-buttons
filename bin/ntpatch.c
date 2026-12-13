/*
 * ntpatch - enable the two stylus side buttons on Xiaomi Pad 5 (nabu) by
 * patching the Novatek NT36523 touch firmware that is embedded in the kernel
 * image inside the boot partition.
 *
 * Technique and offsets come from josb25/crdroid-nabu-pen-buttons
 * (firmware-only fix): the controller already decodes both side buttons, but
 * the normal pen-report formatter stores zero into the button field.
 * We replace three instructions (same length) so that the decoded state is
 * copied into that field, then recompute the four CRC-32/MPEG-2 fields.
 *
 * Only 25 bytes per firmware blob change. Every write is guarded:
 *   - the boot header must parse
 *   - the 10-byte instruction sequence must be found
 *   - the firmware blob must be self-consistent (header + ILM CRCs)
 *   - an already patched blob is skipped (idempotent)
 *   - original bytes are backed up before writing
 *   - the result is read back and verified
 *
 * Usage:
 *   ntpatch <boot_image> [--check|--apply|--restore] [--backup <file>]
 */
#include <errno.h>
#include <fcntl.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

#define BLOB_SIZE 0x30000u
#define MAX_BLOBS 16
#define MAX_BACKUP 64

static const uint8_t ORIG_SEQ[10] = {0x84, 0x00, 0x10, 0x03, 0x00, 0x4c, 0x00, 0x01, 0x00, 0x41};
static const uint8_t PATCH_SEQ[10] = {0x02, 0x01, 0x00, 0x20, 0x10, 0x03, 0x00, 0x4c, 0x92, 0x08};
static const char *DEFAULT_BACKUP = "/data/adb/nt36523_pen_patch/backup.bin";

/* ------------------------------------------------------------------ CRC */

static uint32_t crc_tab[256];

static void crc_init(void) {
    for (uint32_t i = 0; i < 256; i++) {
        uint32_t c = i << 24;
        for (int k = 0; k < 8; k++)
            c = (c & 0x80000000u) ? ((c << 1) ^ 0x04C11DB7u) : (c << 1);
        crc_tab[i] = c;
    }
}

/* CRC-32/MPEG-2: poly 0x04C11DB7, init 0xFFFFFFFF, no reflection, no final XOR */
static uint32_t crc32mpeg2(const uint8_t *p, size_t n) {
    uint32_t c = 0xFFFFFFFFu;
    for (size_t i = 0; i < n; i++)
        c = (c << 8) ^ crc_tab[((c >> 24) ^ p[i]) & 0xFFu];
    return c;
}

static uint32_t rd32(const uint8_t *p) {
    return (uint32_t)p[0] | ((uint32_t)p[1] << 8) | ((uint32_t)p[2] << 16) | ((uint32_t)p[3] << 24);
}

static void wr32(uint8_t *p, uint32_t v) {
    p[0] = (uint8_t)(v & 0xff);
    p[1] = (uint8_t)((v >> 8) & 0xff);
    p[2] = (uint8_t)((v >> 16) & 0xff);
    p[3] = (uint8_t)((v >> 24) & 0xff);
}

/* ------------------------------------------------------------------ blob */

typedef struct {
    uint64_t file_off;   /* absolute offset of the blob in the boot image */
    size_t seq_off;      /* offset of the 10-byte sequence inside the blob */
    int patched;         /* 1 = already patched, 0 = original */
    uint8_t *data;       /* BLOB_SIZE bytes */
} blob_t;

static int blob_validate(const uint8_t *b) {
    if (rd32(b + 0x18) != rd32(b + 0x118)) return 0;               /* both cascade headers */
    if (crc32mpeg2(b, 0xfc) != rd32(b + 0xfc)) return 0;           /* header CRC 1 */
    if (crc32mpeg2(b + 0x100, 0xfc) != rd32(b + 0x1fc)) return 0;  /* header CRC 2 */
    uint32_t ilm_size = rd32(b + 0x08);
    if (ilm_size == 0 || ilm_size + 0x200 + 2 > BLOB_SIZE) return 0;
    if (crc32mpeg2(b + 0x200, (size_t)ilm_size + 1) != rd32(b + 0x18)) return 0; /* ILM CRC */
    return 1;
}

static void blob_apply_patch(uint8_t *b, size_t seq_off) {
    memcpy(b + seq_off, PATCH_SEQ, 10);
    uint32_t ilm_size = rd32(b + 0x08);
    uint32_t ilm_crc = crc32mpeg2(b + 0x200, (size_t)ilm_size + 1);
    wr32(b + 0x18, ilm_crc);
    wr32(b + 0x118, ilm_crc);
    wr32(b + 0xfc, crc32mpeg2(b, 0xfc));
    wr32(b + 0x1fc, crc32mpeg2(b + 0x100, 0xfc));
}

/* Locate a firmware blob that contains `seq` at the given kernel hit offset. */
static int locate_blob(const uint8_t *kernel, size_t ksize, size_t hit, const uint8_t *seq,
                       uint64_t kbase, blob_t *out) {
    size_t lo = (hit > 0x20000) ? hit - 0x20000 : 0;
    for (size_t start = lo; start + BLOB_SIZE <= ksize && start + 0x1000 <= hit; start++) {
        const uint8_t *b = kernel + start;
        if (memcmp(b + (hit - start), seq, 10) != 0) continue;
        if (rd32(b + 0x18) != rd32(b + 0x118)) continue;       /* cheap prefilter */
        if (!blob_validate(b)) continue;
        out->file_off = kbase + start;
        out->seq_off = hit - start;
        out->patched = (seq == PATCH_SEQ) ? 1 : 0;
        out->data = (uint8_t *)malloc(BLOB_SIZE);
        if (!out->data) return 0;
        memcpy(out->data, b, BLOB_SIZE);
        return 1;
    }
    return 0;
}

/* ------------------------------------------------------------------ backup */

typedef struct {
    uint64_t off;
    uint32_t len;
    uint8_t data[MAX_BACKUP];
} backup_entry;

static int backup_write(const char *path, backup_entry *e, int n) {
    FILE *f = fopen(path, "wb");
    if (!f) {
        fprintf(stderr, "backup: cannot write %s: %s\n", path, strerror(errno));
        return 0;
    }
    fwrite("NTPB1", 1, 5, f);
    uint32_t cnt = (uint32_t)n;
    fwrite(&cnt, 4, 1, f);
    for (int i = 0; i < n; i++) {
        fwrite(&e[i].off, 8, 1, f);
        fwrite(&e[i].len, 4, 1, f);
        fwrite(e[i].data, 1, e[i].len, f);
    }
    fflush(f);
    fsync(fileno(f));
    fclose(f);
    return 1;
}

static int backup_read(const char *path, backup_entry *e, int max, int *n) {
    FILE *f = fopen(path, "rb");
    if (!f) return 0;
    char magic[5] = {0};
    if (fread(magic, 1, 5, f) != 5 || memcmp(magic, "NTPB1", 5) != 0) { fclose(f); return 0; }
    uint32_t cnt = 0;
    if (fread(&cnt, 4, 1, f) != 1) { fclose(f); return 0; }
    if (cnt > (uint32_t)max) { fclose(f); return 0; }
    for (uint32_t i = 0; i < cnt; i++) {
        if (fread(&e[i].off, 8, 1, f) != 1) { fclose(f); return 0; }
        if (fread(&e[i].len, 4, 1, f) != 1) { fclose(f); return 0; }
        if (e[i].len > MAX_BACKUP) { fclose(f); return 0; }
        if (fread(e[i].data, 1, e[i].len, f) != e[i].len) { fclose(f); return 0; }
    }
    *n = (int)cnt;
    fclose(f);
    return 1;
}

/* ------------------------------------------------------------------ main */

int main(int argc, char **argv) {
    const char *path = NULL;
    const char *backup_path = DEFAULT_BACKUP;
    int mode = 0; /* 0 apply, 1 check, 2 restore */

    for (int i = 1; i < argc; i++) {
        if (!strcmp(argv[i], "--check")) mode = 1;
        else if (!strcmp(argv[i], "--apply")) mode = 0;
        else if (!strcmp(argv[i], "--restore")) mode = 2;
        else if (!strcmp(argv[i], "--backup") && i + 1 < argc) backup_path = argv[++i];
        else if (argv[i][0] != '-') path = argv[i];
    }
    if (!path) {
        fprintf(stderr, "usage: %s <boot_image> [--check|--apply|--restore] [--backup file]\n", argv[0]);
        return 2;
    }

    crc_init();

    int fd = open(path, (mode == 1) ? O_RDONLY : O_RDWR);
    if (fd < 0) {
        fprintf(stderr, "cannot open %s: %s\n", path, strerror(errno));
        return 1;
    }

    /* ---- parse boot header ---- */
    uint8_t hdr[4096];
    if (pread(fd, hdr, sizeof(hdr), 0) != (ssize_t)sizeof(hdr)) {
        fprintf(stderr, "cannot read boot header\n");
        return 1;
    }
    if (memcmp(hdr, "ANDROID!", 8) != 0) {
        fprintf(stderr, "not an Android boot image (bad magic)\n");
        return 1;
    }
    uint32_t kernel_size = rd32(hdr + 8);
    uint32_t page = rd32(hdr + 36);
    if (page < 1024 || page > 65536 || (page & (page - 1)) != 0) page = 4096; /* header v3/v4 */
    if (kernel_size == 0 || kernel_size > 256u * 1024 * 1024) {
        fprintf(stderr, "implausible kernel_size=%u\n", kernel_size);
        return 1;
    }
    uint64_t kbase = page;
    size_t ksize = ((size_t)kernel_size + page - 1) / page * page;
    uint8_t *kernel = (uint8_t *)malloc(ksize);
    if (!kernel) {
        fprintf(stderr, "out of memory (%zu bytes)\n", ksize);
        return 1;
    }
    ssize_t got = pread(fd, kernel, ksize, (off_t)kbase);
    if (got != (ssize_t)ksize) {
        fprintf(stderr, "short read of kernel region (%zd/%zu)\n", got, ksize);
        return 1;
    }
    printf("boot image: %s\n  kernel @ 0x%llx size %u (region %zu)\n", path,
           (unsigned long long)kbase, kernel_size, ksize);

    /* ---- restore mode ---- */
    if (mode == 2) {
        backup_entry e[256];
        int n = 0;
        if (!backup_read(backup_path, e, 256, &n)) {
            fprintf(stderr, "no usable backup at %s\n", backup_path);
            return 1;
        }
        for (int i = 0; i < n; i++) {
            if (pwrite(fd, e[i].data, e[i].len, (off_t)e[i].off) != (ssize_t)e[i].len) {
                fprintf(stderr, "restore write failed at 0x%llx\n", (unsigned long long)e[i].off);
                return 1;
            }
        }
        fsync(fd);
        printf("restored %d byte ranges from %s\n", n, backup_path);
        return 0;
    }

    /* ---- find blobs (original and already patched) ---- */
    blob_t blobs[MAX_BLOBS];
    int nb = 0;
    for (int pass = 0; pass < 2; pass++) {
        const uint8_t *seq = (pass == 0) ? ORIG_SEQ : PATCH_SEQ;
        size_t i = 0;
        while (i + 10 <= ksize && nb < MAX_BLOBS) {
            size_t hit = i;
            while (hit + 10 <= ksize && memcmp(kernel + hit, seq, 10) != 0) hit++;
            if (hit + 10 > ksize) break;
            int dup = 0;
            for (int k = 0; k < nb; k++)
                if (blobs[k].file_off == kbase + hit) dup = 1;
            blob_t b;
            if (!dup && locate_blob(kernel, ksize, hit, seq, kbase, &b)) {
                int exists = 0;
                for (int k = 0; k < nb; k++)
                    if (blobs[k].file_off == b.file_off) exists = 1;
                if (!exists) blobs[nb++] = b;
                else free(b.data);
            }
            i = hit + 1;
        }
    }

    if (nb == 0) {
        printf("no NT36523 firmware blob found - nothing to do (unsupported device/firmware)\n");
        return 3;
    }

    int todo = 0;
    for (int i = 0; i < nb; i++) {
        printf("  blob %d @ 0x%llx  seq_off=0x%zx  %s\n", i, (unsigned long long)blobs[i].file_off,
               blobs[i].seq_off, blobs[i].patched ? "already patched" : "original");
        if (!blobs[i].patched) todo++;
    }

    if (mode == 1) {
        printf("check done: %d blob(s), %d need patching\n", nb, todo);
        return todo ? 4 : 0;
    }
    if (todo == 0) {
        printf("already patched - nothing to do\n");
        return 0;
    }

    /* ---- apply ---- */
    backup_entry entries[256];
    int ne = 0;
    for (int i = 0; i < nb; i++) {
        if (blobs[i].patched) continue;
        uint8_t *orig = (uint8_t *)malloc(BLOB_SIZE);
        if (!orig) return 1;
        memcpy(orig, blobs[i].data, BLOB_SIZE);
        blob_apply_patch(blobs[i].data, blobs[i].seq_off);
        if (!blob_validate(blobs[i].data)) {
            fprintf(stderr, "post-patch validation failed for blob %d - aborting\n", i);
            return 1;
        }
        /* record only the bytes that actually differ */
        for (size_t off = 0; off < BLOB_SIZE && ne < 256; off++) {
            if (orig[off] == blobs[i].data[off]) continue;
            backup_entry *e = &entries[ne];
            e->off = blobs[i].file_off + off;
            uint32_t len = 0;
            while (off + len < BLOB_SIZE && orig[off + len] != blobs[i].data[off + len]
                   && len < MAX_BACKUP) {
                e->data[len] = orig[off + len];
                len++;
            }
            e->len = len;
            ne++;
            off += len - 1;
        }
        free(orig);
    }

    if (!backup_write(backup_path, entries, ne)) {
        fprintf(stderr, "refusing to patch without a backup\n");
        return 1;
    }
    printf("backup written: %s (%d ranges)\n", backup_path, ne);

    /* write only the differing bytes of each patched blob */
    for (int i = 0; i < nb; i++) {
        if (blobs[i].patched) continue;
        /* diff against what is currently on disk */
        uint8_t *cur = (uint8_t *)malloc(BLOB_SIZE);
        if (!cur) return 1;
        if (pread(fd, cur, BLOB_SIZE, (off_t)blobs[i].file_off) != (ssize_t)BLOB_SIZE) {
            fprintf(stderr, "cannot re-read blob %d\n", i);
            return 1;
        }
        for (size_t off = 0; off < BLOB_SIZE; off++) {
            if (cur[off] == blobs[i].data[off]) continue;
            size_t len = 0;
            while (off + len < BLOB_SIZE && cur[off + len] != blobs[i].data[off + len]) len++;
            if (pwrite(fd, blobs[i].data + off, len, (off_t)(blobs[i].file_off + off))
                != (ssize_t)len) {
                fprintf(stderr, "write failed at blob %d offset 0x%zx\n", i, off);
                return 1;
            }
            off += len - 1;
        }
        free(cur);
    }
    fsync(fd);

    /* ---- verify by reading back ---- */
    for (int i = 0; i < nb; i++) {
        if (blobs[i].patched) continue;
        uint8_t *back = (uint8_t *)malloc(BLOB_SIZE);
        if (!back) return 1;
        if (pread(fd, back, BLOB_SIZE, (off_t)blobs[i].file_off) != (ssize_t)BLOB_SIZE) {
            fprintf(stderr, "verify read failed\n");
            return 1;
        }
        if (memcmp(back, blobs[i].data, BLOB_SIZE) != 0 || !blob_validate(back)) {
            fprintf(stderr, "verify FAILED for blob %d\n", i);
            return 1;
        }
        free(back);
        printf("  blob %d patched and verified\n", i);
    }

    printf("done: %d blob(s) patched\n", todo);
    close(fd);
    return 0;
}
