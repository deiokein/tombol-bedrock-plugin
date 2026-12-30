# TombolBedrock

Kebutuhan: server Paper 1.21.4 atau lebih baru, Geyser, dan Floodgate.

## Build
Perlu JDK 21 atau lebih baru dan Maven. Di folder ini jalankan:

    mvn clean package

Hasilnya: target/TombolBedrock-1.0.0.jar. Salin ke folder plugins/, lalu restart server.

## Pemakaian
- Pemain Bedrock mendapat item "Menu Tombol"; gunakan item itu atau ketik /tombol.
- "Atur Penempatan": pilih slot hotbar item dan urutan tombol (tersimpan per pemain).
- Tambah atau ubah tombol di plugins/TombolBedrock/config.yml, lalu /tombol reload.
