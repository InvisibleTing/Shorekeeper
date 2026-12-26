"""Crea tres EPUB mínimos para probar el borrado de archivos."""
import zipfile,sys,os
os.makedirs(sys.argv[1],exist_ok=True)
for n in ('Libro Uno','Libro Dos','Libro Tres'):
    with zipfile.ZipFile(f'{sys.argv[1]}/{n}.epub','w') as z:
        z.writestr('mimetype','application/epub+zip')
        z.writestr('META-INF/container.xml','<?xml version="1.0"?><container xmlns="urn:oasis:names:tc:opendocument:xmlns:container" version="1.0"><rootfiles><rootfile full-path="c.opf" media-type="application/oebps-package+xml"/></rootfiles></container>')
        ch=range(1,4)
        z.writestr('c.opf',f'<?xml version="1.0"?><package xmlns="http://www.idpf.org/2007/opf" xmlns:dc="http://purl.org/dc/elements/1.1/" version="2.0"><metadata><dc:title>{n}</dc:title></metadata><manifest>'+''.join(f'<item id="c{i}" href="c{i}.xhtml" media-type="application/xhtml+xml"/>' for i in ch)+'</manifest><spine>'+''.join(f'<itemref idref="c{i}"/>' for i in ch)+'</spine></package>')
        for i in ch: z.writestr(f'c{i}.xhtml',f'<html><body><h1>Capítulo {i} de {n}</h1><p>{"La marea subió despacio sobre las piedras. "*6}</p></body></html>')
