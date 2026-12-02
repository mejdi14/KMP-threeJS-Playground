"""Vectorised, seeded noise in numpy: Perlin 2D/3D, fBm, ridged and 2D Voronoi.

Everything here is deterministic for a given seed so the island rebuilds identically.
"""
import numpy as np


def _perm(seed):
    rng = np.random.default_rng(seed)
    p = rng.permutation(256)
    return np.concatenate([p, p]).astype(np.int64)


def _fade(t):
    return t * t * t * (t * (t * 6 - 15) + 10)


_G2 = np.array([(np.cos(a), np.sin(a)) for a in np.linspace(0, 2 * np.pi, 16, endpoint=False)])
_G3 = np.array([
    (1, 1, 0), (-1, 1, 0), (1, -1, 0), (-1, -1, 0), (1, 0, 1), (-1, 0, 1), (1, 0, -1), (-1, 0, -1),
    (0, 1, 1), (0, -1, 1), (0, 1, -1), (0, -1, -1), (1, 1, 0), (-1, 1, 0), (0, -1, 1), (0, -1, -1),
], dtype=float)


def perlin2(x, y, seed=0):
    p = _perm(seed)
    xi = np.floor(x).astype(np.int64)
    yi = np.floor(y).astype(np.int64)
    xf = x - xi
    yf = y - yi
    xi &= 255
    yi &= 255
    u = _fade(xf)
    v = _fade(yf)

    def g(ix, iy, dx, dy):
        h = p[p[ix] + iy] & 15
        gr = _G2[h]
        return gr[..., 0] * dx + gr[..., 1] * dy

    n00 = g(xi, yi, xf, yf)
    n10 = g(xi + 1, yi, xf - 1, yf)
    n01 = g(xi, yi + 1, xf, yf - 1)
    n11 = g(xi + 1, yi + 1, xf - 1, yf - 1)
    a = n00 + u * (n10 - n00)
    b = n01 + u * (n11 - n01)
    return (a + v * (b - a)) * 1.41


def perlin3(x, y, z, seed=0):
    p = _perm(seed)
    xi = np.floor(x).astype(np.int64)
    yi = np.floor(y).astype(np.int64)
    zi = np.floor(z).astype(np.int64)
    xf, yf, zf = x - xi, y - yi, z - zi
    xi &= 255
    yi &= 255
    zi &= 255
    u, v, w = _fade(xf), _fade(yf), _fade(zf)

    def g(ix, iy, iz, dx, dy, dz):
        h = p[p[p[ix] + iy] + iz] & 15
        gr = _G3[h]
        return gr[..., 0] * dx + gr[..., 1] * dy + gr[..., 2] * dz

    c000 = g(xi, yi, zi, xf, yf, zf)
    c100 = g(xi + 1, yi, zi, xf - 1, yf, zf)
    c010 = g(xi, yi + 1, zi, xf, yf - 1, zf)
    c110 = g(xi + 1, yi + 1, zi, xf - 1, yf - 1, zf)
    c001 = g(xi, yi, zi + 1, xf, yf, zf - 1)
    c101 = g(xi + 1, yi, zi + 1, xf - 1, yf, zf - 1)
    c011 = g(xi, yi + 1, zi + 1, xf, yf - 1, zf - 1)
    c111 = g(xi + 1, yi + 1, zi + 1, xf - 1, yf - 1, zf - 1)
    x00 = c000 + u * (c100 - c000)
    x10 = c010 + u * (c110 - c010)
    x01 = c001 + u * (c101 - c001)
    x11 = c011 + u * (c111 - c011)
    y0 = x00 + v * (x10 - x00)
    y1 = x01 + v * (x11 - x01)
    return y0 + w * (y1 - y0)


def fbm2(x, y, octaves=5, lac=2.0, gain=0.5, seed=0):
    total = np.zeros_like(x, dtype=float)
    amp, freq, norm = 1.0, 1.0, 0.0
    for o in range(octaves):
        total += amp * perlin2(x * freq, y * freq, seed + o * 31)
        norm += amp
        amp *= gain
        freq *= lac
    return total / norm


def fbm3(x, y, z, octaves=5, lac=2.0, gain=0.5, seed=0):
    total = np.zeros_like(x, dtype=float)
    amp, freq, norm = 1.0, 1.0, 0.0
    for o in range(octaves):
        total += amp * perlin3(x * freq, y * freq, z * freq, seed + o * 17)
        norm += amp
        amp *= gain
        freq *= lac
    return total / norm


def ridged3(x, y, z, octaves=4, seed=0):
    total = np.zeros_like(x, dtype=float)
    amp, freq, norm = 1.0, 1.0, 0.0
    for o in range(octaves):
        n = 1.0 - np.abs(perlin3(x * freq, y * freq, z * freq, seed + o * 13))
        total += amp * n * n
        norm += amp
        amp *= 0.5
        freq *= 2.1
    return total / norm


def _hash2(ix, iy, seed):
    h = (ix * 374761393 + iy * 668265263 + seed * 2147483647) & 0xFFFFFFFF
    h = ((h ^ (h >> 13)) * 1274126177) & 0xFFFFFFFF
    h = h ^ (h >> 16)
    return h


def voronoi2(x, y, jitter=0.85, seed=0):
    """Return (f1, f2, cell_rand) for 2D points. cell_rand in [0,1) identifies the nearest cell."""
    xi = np.floor(x).astype(np.int64)
    yi = np.floor(y).astype(np.int64)
    f1 = np.full(x.shape, 1e9)
    f2 = np.full(x.shape, 1e9)
    cid = np.zeros(x.shape)
    for dx in (-1, 0, 1):
        for dy in (-1, 0, 1):
            cx = xi + dx
            cy = yi + dy
            h = _hash2(cx, cy, seed)
            jx = ((h & 0xFFFF) / 65535.0 - 0.5) * jitter + 0.5
            jy = (((h >> 16) & 0xFFFF) / 65535.0 - 0.5) * jitter + 0.5
            px = cx + jx
            py = cy + jy
            d = np.sqrt((px - x) ** 2 + (py - y) ** 2)
            r = (_hash2(cx, cy, seed + 7) & 0xFFFFFF) / float(0xFFFFFF)
            closer = d < f1
            f2 = np.where(closer, f1, np.minimum(f2, d))
            cid = np.where(closer, r, cid)
            f1 = np.where(closer, d, f1)
    return f1, f2, cid


def smoothstep(e0, e1, x):
    t = np.clip((x - e0) / (e1 - e0), 0.0, 1.0)
    return t * t * (3 - 2 * t)


def blocks2(x, y, sx=1.3, sy=0.9, angle=0.3, seed=0, warp=0.0, centers=False):
    """Running-bond rectangular blocks. Returns (edge_dist_m, block_rand in [0,1)) [+ (cx, cy)]."""
    if warp:
        x = x + warp * perlin2(x * 0.7 + 3.3, y * 0.7, seed + 101)
        y = y + warp * perlin2(x * 0.7, y * 0.7 - 5.1, seed + 102)
    ca, sa = np.cos(angle), np.sin(angle)
    u = ca * x + sa * y
    v = -sa * x + ca * y
    row = np.floor(v / sy).astype(np.int64)
    shift = (_hash2(row, row * 3 + 1, seed) & 0xFFFF) / 65535.0
    uu = u / sx + shift
    col = np.floor(uu).astype(np.int64)
    fu = uu - col
    fv = v / sy - row
    edge = np.minimum(np.minimum(fu, 1 - fu) * sx, np.minimum(fv, 1 - fv) * sy)
    rid = (_hash2(col, row, seed + 5) & 0xFFFFFF) / float(0xFFFFFF)
    if centers:
        cu = (col + 0.5 - shift) * sx
        cv = (row + 0.5) * sy
        return edge, rid, ca * cu - sa * cv, sa * cu + ca * cv
    return edge, rid
