import sharp from 'sharp';
import { fileURLToPath } from 'node:url';
const colors = ['#e07a5f', '#3d405b', '#81b29a', '#f2cc8f', '#6d597a', '#457b9d'];
for (const [i, c] of colors.entries()) {
  const svg = `<svg xmlns="http://www.w3.org/2000/svg" width="4000" height="3000"><rect width="100%" height="100%" fill="${c}"/><circle cx="${800 + i * 450}" cy="1500" r="700" fill="white" fill-opacity="0.35"/><text x="200" y="2800" font-size="320" fill="white" font-family="Helvetica">Sendu sample ${i + 1}</text></svg>`;
  await sharp(Buffer.from(svg)).jpeg({ quality: 92 }).toFile(fileURLToPath(new URL(`photo${i + 1}.jpg`, import.meta.url)));
}
console.log('ok');
