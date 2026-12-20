# Mazzo: guía del logo

## 1. El logo
- **Idea:** dos cartas en abanico que se cruzan. Una es la tuya y otra la de tu amigo. El hueco donde se solapan es lo que compartís, de donde sale tu mazo.
- **Versiones:** horizontal (principal) · apilada · solo símbolo · solo wordmark.
- **Masters:** `mazzo-symbol.svg`, `mazzo-symbol-small.svg`, `mazzo-horizontal.svg`, `mazzo-horizontal-reversed.svg`, `mazzo-stacked.svg`, `mazzo-wordmark.svg`.
- **Exportados:** `dist/` contiene las versiones negra, blanca y a una tinta, el icono de app, el favicon y el set web (`dist/symbol/head-snippet.html`).
- El hueco es un **recorte real**, no una forma blanca, así que siempre deja ver el fondo.

## 2. Espacio de respeto
Deja libre alrededor del logo **1 × la altura de la "o"** del wordmark (o ¼ del alto del símbolo si va solo).

## 3. Tamaño mínimo
| Versión | Pantalla | Impresión |
|---|---|---|
| Horizontal | 96 px de ancho | 25 mm |
| Símbolo | 32 px (por debajo, `mazzo-symbol-small.svg` / favicon) | 6 mm |

## 4. Color
| Nombre | HEX | RGB | CMYK (aprox.) | Pantone (aprox.) |
|---|---|---|---|---|
| Brasa (primario) | `#F4562A` | 244 86 42 | 0 65 83 4 | ~171 C |
| Tinta | `#231A15` | 35 26 21 | 0 26 40 86 | ~Black 4 C |
| Crema (fondo) | `#FFF4E6` | 255 244 230 | 0 4 10 0 | — |

Los valores Pantone y CMYK son aproximados. Compruébalos con una guía física antes de imprimir.

**Combinaciones aprobadas:** símbolo brasa + texto tinta sobre blanco o crema · todo en blanco sobre brasa o tinta · todo en tinta sobre crema · todo en negro sobre blanco.

**Accesibilidad:** el brasa sobre blanco da un contraste de 3,4:1. Vale para el logo e iconos, pero **no para texto pequeño**. Para texto usa tinta sobre crema (15,7:1) o brasa sobre tinta (5,1:1).

## 5. Tipografía
El wordmark está dibujado a medida: geométrico monolínea, con las "z" a 45° exactos. No es una fuente, así que no lo escribas con un teclado.
Para la UI se propone una sans geométrica con licencia abierta (p. ej. Outfit o Plus Jakarta Sans, ambas OFL). Está pendiente de confirmar.

## 6. No hacer
No estirar · no rotar (el abanico ya tiene su ángulo) · no rellenar el hueco · no cambiar los colores fuera de la paleta · no añadir sombras, degradados ni brillo holográfico · no reordenar ni redimensionar las partes de la versión horizontal · no usar iconografía de un TCG concreto junto al símbolo.

## 7. Notas de entrega
- El símbolo y el wordmark pasan `svg_audit.py` sin avisos: sin texto vivo, sin trazos ni rasters, y con ángulos limpios (9°/15°/45°).
- `build.py` regenera los masters. El wordmark se pasa a contornos con Inkscape (*stroke to path*).
- Pendiente: búsqueda profesional de marca registrada y prueba del icono en un móvil real.
