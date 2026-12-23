# -*- coding: utf-8 -*-
"""侧边工具：PDF 每页渲染成 PNG，并打包 zip。"""
import os
import zipfile


def _select_pages(spec, total):
    if not spec:
        return list(range(1, total + 1))
    if isinstance(spec, (list, tuple, set)):
        pages = sorted({int(n) for n in spec})
        if not pages:
            raise ValueError("页码范围为空")
        for n in pages:
            if n < 1 or n > total:
                raise ValueError(f"页码 {n} 超出 1-{total}")
        return pages
    pages = set()
    for part in str(spec).replace("，", ",").split(","):
        part = part.strip()
        if not part:
            continue
        if "-" in part:
            a, b = part.split("-", 1)
            a, b = int(a.strip()), int(b.strip())
            if a < 1 or b > total or a > b:
                raise ValueError(f"页码范围 {part} 超出 1-{total}")
            pages.update(range(a, b + 1))
        else:
            n = int(part)
            if n < 1 or n > total:
                raise ValueError(f"页码 {n} 超出 1-{total}")
            pages.add(n)
    if not pages:
        raise ValueError("页码范围为空")
    return sorted(pages)


def pdf_page_texts(pdf_path, pages=None):
    """提取指定页的文字层（不渲染图片）。

    返回 {pages: [页码], texts: {页码: 文本}, total_pages: 总页数}。
    数字版 PDF 可跳过视觉模型，直接用这里的文字。
    """
    import pymupdf
    doc = pymupdf.open(pdf_path)
    if doc.needs_pass:
        if not doc.authenticate(""):
            doc.close()
            raise ValueError("PDF 有密码保护，无法读取")
    count = doc.page_count
    if not count:
        doc.close()
        raise ValueError("PDF 没有页面")
    try:
        selected = _select_pages(pages, count)
        texts = {p: (doc[p - 1].get_text("text") or "") for p in selected}
    finally:
        doc.close()
    return {"pages": selected, "texts": texts, "total_pages": count}


def pdf_to_images_zip(pdf_path, out_dir, dpi=150, prefix="PDF", pages=None):
    """把 PDF 按页渲染为 PNG，输出文件为 out_dir/prefix_PDF转图片.zip。
    返回 {zip_path, count, images}。
    """
    import pymupdf
    os.makedirs(out_dir, exist_ok=True)
    doc = pymupdf.open(pdf_path)
    if doc.needs_pass:
        if not doc.authenticate(""):
            doc.close()
            raise ValueError("PDF 有密码保护，无法转换")
    count = doc.page_count
    if not count:
        doc.close()
        raise ValueError("PDF 没有页面")
    try:
        selected = _select_pages(pages, count)
    except Exception:
        doc.close()
        raise
    zoom = max(0.5, min(4.0, float(dpi) / 72.0))
    mat = pymupdf.Matrix(zoom, zoom)
    images = []
    for pno in selected:
        page = doc[pno - 1]
        pix = page.get_pixmap(matrix=mat, alpha=False)
        fp = os.path.join(out_dir, f"page_{pno:03d}.png")
        pix.save(fp)
        images.append(fp)
    doc.close()
    zip_path = os.path.join(out_dir, (prefix or "PDF") + "_PDF转图片.zip")
    with zipfile.ZipFile(zip_path, "w", zipfile.ZIP_DEFLATED) as z:
        for fp in images:
            z.write(fp, os.path.basename(fp))
    return {"zip_path": zip_path, "count": len(images), "images": images, "pages": selected,
            "total_pages": count}
