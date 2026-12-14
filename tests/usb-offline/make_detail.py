"""Generate an A4 grid with a PDF/X detection marker, without an external color profile."""
from pathlib import Path
import pymupdf as pdf
import math

dest=Path(__file__).with_name("A4-detail.pdf")
doc=pdf.open()
doc.xref_set_key(doc.pdf_catalog(),"OutputIntents","[ << /Type /OutputIntent /S /GTS_PDFX /OutputConditionIdentifier (Synthetic marker) >> ]")
page=doc.new_page(width=595,height=842)
page.draw_rect((25,25,570,817),width=.45)
page.insert_text((50,60),"PrintLab | PDF/X marker - synthetic detail test",fontsize=15)
for i,size in enumerate([5,6,7,8,9]):
 page.insert_text((55,90+22*i),"0123456789 ABCDEFGH ijklmn 0.25 0.50 1.00 2.00",fontsize=size)
for group,(y0,w) in enumerate([(225,.2),(410,.3),(595,.5)]):
 page.insert_text((50,y0-10),f"{w:.2f} pt / 0.65 gray / 21 x 11 strokes",fontsize=8)
 for col in range(21):
    x=60+23*col
    page.draw_line((x,y0),(x,y0+130),color=(0.65,),width=w)
 for row in range(11):
    y=y0+13*row
    page.draw_line((60,y),(520,y),color=(0.65,),width=w)
 # Keep graph below the text and away from the boundary measurement strips.
 path=[(90+i,y0+65+38*math.sin(i/47.0)) for i in range(400)]
 page.draw_polyline(path,color=(0.01,.2,.7),width=.65)
page.insert_text((50,775),"10 mm safe area   |   black border   |   one page",fontsize=9)
doc.save(dest,deflate=True,no_new_id=True)
