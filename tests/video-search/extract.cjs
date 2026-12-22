// Skrypt odczytu jako wyrażenie do wykonania na stronie; składany tak samo jak w VideoSearchEngine.kt.
const fs = require('fs');
const path = require('path');

const file = path.join(__dirname, '../../app/src/main/assets/clint-ext/video_search_extract.js');
const body = fs.readFileSync(file, 'utf8').split('var bgvsExtract = ')[1].trim().replace(/;$/, '');
module.exports = `(${body})(document, location, window, getComputedStyle)`;
