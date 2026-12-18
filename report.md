downloaded https://essentia.upf.edu/models/feature-extractors/discogs-effnet/discogs-effnet-bs64-1.pb (17936 KB)
downloaded https://essentia.upf.edu/models/feature-extractors/discogs-effnet/discogs-effnet-bs64-1.json (14 KB)
downloaded https://essentia.upf.edu/models/feature-extractors/discogs-effnet/discogs-effnet-bsdynamic-1.onnx (17605 KB)
effnet schema: {"inputs": [{"name": "serving_default_melspectrogram", "type": "float", "shape": [64, 128, 96]}], "outputs": [{"name": "PartitionedCall:0", "type": "float", "shape": [64, 400], "op": "Sigmoid", "output_purpose": "predictions"}, {"name": "PartitionedCall:1", "type": "float", "shape": [64, 1280], "op": "Flatten", "output_purpose": "embeddings"}]}
effnet classes: 400 e.g. ['Blues---Boogie Woogie', 'Blues---Chicago Blues', 'Blues---Country Blues', 'Blues---Delta Blues', 'Blues---Electric Blues']
onnx input melspectrogram ['batch_size', 128, 96] tensor(float)
onnx output activations ['batch_size', 400] tensor(float)
onnx output embeddings ['batch_size', 1280] tensor(float)
onnx activations -> (3, 400) range 2.9802322387695312e-08 0.2619003653526306
onnx embeddings -> (3, 1280) range -0.07765457034111023 0.49397754669189453
running: onnx2tf -i work/effnet.onnx -o work/eff_tf -ois melspectrogram:1,128,96 -kat melspectrogram -osd -coion
onnx2tf exit 0
tflite file effnet_float16.tflite 8859 KB
effnet_float16.tflite inputs [('melspectrogram', [np.int32(1), np.int32(128), np.int32(96)], "<class 'numpy.float32'>")]
effnet_float16.tflite outputs [('Identity', [np.int32(1), np.int32(400)], "<class 'numpy.float32'>"), ('Identity_1', [np.int32(1), np.int32(1280)], "<class 'numpy.float32'>")]
  effnet_float16.tflite output Identity vs onnx output 0: max abs diff 0.01284
  effnet_float16.tflite output Identity_1 vs onnx output 1: max abs diff 0.00374
tflite file effnet_float32.tflite 17627 KB
effnet_float32.tflite inputs [('melspectrogram', [np.int32(1), np.int32(128), np.int32(96)], "<class 'numpy.float32'>")]
effnet_float32.tflite outputs [('Identity', [np.int32(1), np.int32(400)], "<class 'numpy.float32'>"), ('Identity_1', [np.int32(1), np.int32(1280)], "<class 'numpy.float32'>")]
  effnet_float32.tflite output Identity vs onnx output 0: max abs diff 0.00000
  effnet_float32.tflite output Identity_1 vs onnx output 1: max abs diff 0.00000
downloaded https://essentia.upf.edu/models/classification-heads/mtg_jamendo_instrument/mtg_jamendo_instrument-discogs-effnet-1.pb (2643 KB)
downloaded https://essentia.upf.edu/models/classification-heads/mtg_jamendo_instrument/mtg_jamendo_instrument-discogs-effnet-1.json (3 KB)
head mtg_jamendo_instrument: layers [(1280, 512), (512, 40)] acts ['relu', 'sigmoid'] classes ['accordion', 'acousticbassguitar', 'acousticguitar', 'bass', 'beat', 'bell', 'bongo', 'brass', 'cello', 'clarinet', 'classicalguitar', 'computer', 'doublebass', 'drummachine', 'drums', 'electricguitar', 'electricpiano', 'flute', 'guitar', 'harmonica', 'harp', 'horn', 'keyboard', 'oboe', 'orchestra', 'organ', 'pad', 'percussion', 'piano', 'pipeorgan', 'rhodes', 'sampler', 'saxophone', 'strings', 'synthesizer', 'trombone', 'trumpet', 'viola', 'violin', 'voice'] maxdiff 1.49e-07
downloaded https://essentia.upf.edu/models/classification-heads/mtg_jamendo_genre/mtg_jamendo_genre-discogs-effnet-1.pb (2737 KB)
downloaded https://essentia.upf.edu/models/classification-heads/mtg_jamendo_genre/mtg_jamendo_genre-discogs-effnet-1.json (4 KB)
head mtg_jamendo_genre: layers [(1280, 512), (512, 87)] acts ['relu', 'sigmoid'] classes ['60s', '70s', '80s', '90s', 'acidjazz', 'alternative', 'alternativerock', 'ambient', 'atmospheric', 'blues', 'bluesrock', 'bossanova', 'breakbeat', 'celtic', 'chanson', 'chillout', 'choir', 'classical', 'classicrock', 'club', 'contemporary', 'country', 'dance', 'darkambient', 'darkwave', 'deephouse', 'disco', 'downtempo', 'drumnbass', 'dub', 'dubstep', 'easylistening', 'edm', 'electronic', 'electronica', 'electropop', 'ethno', 'eurodance', 'experimental', 'folk', 'funk', 'fusion', 'groove', 'grunge', 'hard', 'hardrock', 'hiphop', 'house', 'idm', 'improvisation', 'indie', 'industrial', 'instrumentalpop', 'instrumentalrock', 'jazz', 'jazzfusion', 'latin', 'lounge', 'medieval', 'metal', 'minimal', 'newage', 'newwave', 'orchestral', 'pop', 'popfolk', 'poprock', 'postrock', 'progressive', 'psychedelic', 'punkrock', 'rap', 'reggae', 'rnb', 'rock', 'rocknroll', 'singersongwriter', 'soul', 'soundtrack', 'swing', 'symphonic', 'synthpop', 'techno', 'trance', 'triphop', 'world', 'worldfusion'] maxdiff 8.94e-08
downloaded https://essentia.upf.edu/models/classification-heads/mtg_jamendo_moodtheme/mtg_jamendo_moodtheme-discogs-effnet-1.pb (2675 KB)
downloaded https://essentia.upf.edu/models/classification-heads/mtg_jamendo_moodtheme/mtg_jamendo_moodtheme-discogs-effnet-1.json (3 KB)
head mtg_jamendo_moodtheme: layers [(1280, 512), (512, 56)] acts ['relu', 'sigmoid'] classes ['action', 'adventure', 'advertising', 'background', 'ballad', 'calm', 'children', 'christmas', 'commercial', 'cool', 'corporate', 'dark', 'deep', 'documentary', 'drama', 'dramatic', 'dream', 'emotional', 'energetic', 'epic', 'fast', 'film', 'fun', 'funny', 'game', 'groovy', 'happy', 'heavy', 'holiday', 'hopeful', 'inspiring', 'love', 'meditative', 'melancholic', 'melodic', 'motivational', 'movie', 'nature', 'party', 'positive', 'powerful', 'relaxing', 'retro', 'romantic', 'sad', 'sexy', 'slow', 'soft', 'soundscape', 'space', 'sport', 'summer', 'trailer', 'travel', 'upbeat', 'uplifting'] maxdiff 1.19e-07
downloaded https://essentia.upf.edu/models/classification-heads/mood_happy/mood_happy-discogs-effnet-1.pb (502 KB)
downloaded https://essentia.upf.edu/models/classification-heads/mood_happy/mood_happy-discogs-effnet-1.json (2 KB)
head mood_happy: layers [(1280, 100), (100, 2)] acts ['relu', 'softmax'] classes ['happy', 'non_happy'] maxdiff 1.19e-07
downloaded https://essentia.upf.edu/models/classification-heads/mood_sad/mood_sad-discogs-effnet-1.pb (502 KB)
downloaded https://essentia.upf.edu/models/classification-heads/mood_sad/mood_sad-discogs-effnet-1.json (2 KB)
head mood_sad: layers [(1280, 100), (100, 2)] acts ['relu', 'softmax'] classes ['non_sad', 'sad'] maxdiff 5.96e-08
downloaded https://essentia.upf.edu/models/classification-heads/mood_relaxed/mood_relaxed-discogs-effnet-1.pb (502 KB)
downloaded https://essentia.upf.edu/models/classification-heads/mood_relaxed/mood_relaxed-discogs-effnet-1.json (2 KB)
head mood_relaxed: layers [(1280, 100), (100, 2)] acts ['relu', 'softmax'] classes ['non_relaxed', 'relaxed'] maxdiff 8.94e-08
downloaded https://essentia.upf.edu/models/classification-heads/mood_aggressive/mood_aggressive-discogs-effnet-1.pb (502 KB)
downloaded https://essentia.upf.edu/models/classification-heads/mood_aggressive/mood_aggressive-discogs-effnet-1.json (2 KB)
head mood_aggressive: layers [(1280, 100), (100, 2)] acts ['relu', 'softmax'] classes ['aggressive', 'not_aggressive'] maxdiff 1.19e-07
downloaded https://essentia.upf.edu/models/classification-heads/mood_party/mood_party-discogs-effnet-1.pb (502 KB)
downloaded https://essentia.upf.edu/models/classification-heads/mood_party/mood_party-discogs-effnet-1.json (2 KB)
head mood_party: layers [(1280, 100), (100, 2)] acts ['relu', 'softmax'] classes ['non_party', 'party'] maxdiff 2.38e-07
downloaded https://essentia.upf.edu/models/classification-heads/mood_acoustic/mood_acoustic-discogs-effnet-1.pb (502 KB)
downloaded https://essentia.upf.edu/models/classification-heads/mood_acoustic/mood_acoustic-discogs-effnet-1.json (2 KB)
head mood_acoustic: layers [(1280, 100), (100, 2)] acts ['relu', 'softmax'] classes ['acoustic', 'non_acoustic'] maxdiff 8.94e-08
downloaded https://essentia.upf.edu/models/classification-heads/mood_electronic/mood_electronic-discogs-effnet-1.pb (502 KB)
downloaded https://essentia.upf.edu/models/classification-heads/mood_electronic/mood_electronic-discogs-effnet-1.json (2 KB)
head mood_electronic: layers [(1280, 100), (100, 2)] acts ['relu', 'softmax'] classes ['electronic', 'non_electronic'] maxdiff 5.96e-08
downloaded https://essentia.upf.edu/models/classification-heads/danceability/danceability-discogs-effnet-1.pb (502 KB)
downloaded https://essentia.upf.edu/models/classification-heads/danceability/danceability-discogs-effnet-1.json (1 KB)
head danceability: layers [(1280, 100), (100, 2)] acts ['relu', 'softmax'] classes ['danceable', 'not_danceable'] maxdiff 5.96e-08
downloaded https://essentia.upf.edu/models/classification-heads/voice_instrumental/voice_instrumental-discogs-effnet-1.pb (502 KB)
downloaded https://essentia.upf.edu/models/classification-heads/voice_instrumental/voice_instrumental-discogs-effnet-1.json (1 KB)
head voice_instrumental: layers [(1280, 100), (100, 2)] acts ['relu', 'softmax'] classes ['instrumental', 'voice'] maxdiff 5.96e-08
downloaded https://essentia.upf.edu/models/classification-heads/gender/gender-discogs-effnet-1.pb (502 KB)
downloaded https://essentia.upf.edu/models/classification-heads/gender/gender-discogs-effnet-1.json (1 KB)
head gender: layers [(1280, 100), (100, 2)] acts ['relu', 'softmax'] classes ['female', 'male'] maxdiff 8.94e-08
downloaded https://essentia.upf.edu/models/classification-heads/timbre/timbre-discogs-effnet-1.pb (502 KB)
downloaded https://essentia.upf.edu/models/classification-heads/timbre/timbre-discogs-effnet-1.json (1 KB)
head timbre: layers [(1280, 100), (100, 2)] acts ['relu', 'softmax'] classes ['bright', 'dark'] maxdiff 5.96e-08
downloaded https://essentia.upf.edu/models/classification-heads/tonal_atonal/tonal_atonal-discogs-effnet-1.pb (502 KB)
downloaded https://essentia.upf.edu/models/classification-heads/tonal_atonal/tonal_atonal-discogs-effnet-1.json (1 KB)
head tonal_atonal: layers [(1280, 100), (100, 2)] acts ['relu', 'softmax'] classes ['atonal', 'tonal'] maxdiff 1.19e-07
  failed https://essentia.upf.edu/models/classification-heads/approachability_regression/approachability_regression-discogs-effnet-1.pb: HTTP Error 404: Not Found
  failed https://essentia.upf.edu/models/classification-heads/approachability_regression/approachability_regression-discogs-effnet-1.json: HTTP Error 404: Not Found
  failed https://essentia.upf.edu/models/classification-heads/engagement_regression/engagement_regression-discogs-effnet-1.pb: HTTP Error 404: Not Found
  failed https://essentia.upf.edu/models/classification-heads/engagement_regression/engagement_regression-discogs-effnet-1.json: HTTP Error 404: Not Found
downloaded https://essentia.upf.edu/models/classification-heads/nsynth_instrument/nsynth_instrument-discogs-effnet-1.pb (505 KB)
downloaded https://essentia.upf.edu/models/classification-heads/nsynth_instrument/nsynth_instrument-discogs-effnet-1.json (2 KB)
head nsynth_instrument: layers [(1280, 100), (100, 11)] acts ['relu', 'softmax'] classes ['mallet', 'string', 'reed', 'guitar', 'synth_lead', 'vocal', 'bass', 'flute', 'keyboard', 'brass', 'organ'] maxdiff 2.98e-07
downloaded https://essentia.upf.edu/models/classification-heads/nsynth_acoustic_electronic/nsynth_acoustic_electronic-discogs-effnet-1.pb (502 KB)
downloaded https://essentia.upf.edu/models/classification-heads/nsynth_acoustic_electronic/nsynth_acoustic_electronic-discogs-effnet-1.json (2 KB)
head nsynth_acoustic_electronic: layers [(1280, 100), (100, 2)] acts ['relu', 'softmax'] classes ['acoustic', 'electronic'] maxdiff 5.96e-08
downloaded https://essentia.upf.edu/models/classification-heads/nsynth_bright_dark/nsynth_bright_dark-discogs-effnet-1.pb (502 KB)
downloaded https://essentia.upf.edu/models/classification-heads/nsynth_bright_dark/nsynth_bright_dark-discogs-effnet-1.json (2 KB)
head nsynth_bright_dark: layers [(1280, 100), (100, 2)] acts ['relu', 'softmax'] classes ['bright', 'dark'] maxdiff 5.96e-08
  failed https://essentia.upf.edu/models/classification-heads/deam/deam-discogs-effnet-1.pb: HTTP Error 404: Not Found
  failed https://essentia.upf.edu/models/classification-heads/deam/deam-discogs-effnet-1.json: HTTP Error 404: Not Found
  failed https://essentia.upf.edu/models/classification-heads/emomusic/emomusic-discogs-effnet-1.pb: HTTP Error 404: Not Found
  failed https://essentia.upf.edu/models/classification-heads/emomusic/emomusic-discogs-effnet-1.json: HTTP Error 404: Not Found
  failed https://essentia.upf.edu/models/classification-heads/muse/muse-discogs-effnet-1.pb: HTTP Error 404: Not Found
  failed https://essentia.upf.edu/models/classification-heads/muse/muse-discogs-effnet-1.json: HTTP Error 404: Not Found
heads.bin 7793 KB, 18 heads
downloaded https://storage.googleapis.com/mediapipe-models/audio_classifier/yamnet/float32/latest/yamnet.tflite (4030 KB)
yamnet embedded file yamnet_label_list.txt
yamnet labels 521 ['Speech', 'Child speech, kid speaking', 'Conversation', 'Narration, monologue', 'Babbling']
yamnet inputs [('waveform_binary', [np.int32(15600)], "<class 'numpy.float32'>")]
yamnet outputs [('tower0/network/layer32/final_output', [np.int32(1), np.int32(521)], "<class 'numpy.float32'>")]
yamnet synth top: [('Music', 0.918), ('Synthesizer', 0.059), ('Keyboard (musical)', 0.043), ('Musical instrument', 0.016), ('Electric piano', 0.016)]
OUT effnet.tflite 8859 KB
OUT effnet_labels.json 9 KB
OUT heads.bin 7793 KB
OUT heads.json 7 KB
OUT yamnet.tflite 4030 KB
OUT yamnet_labels.json 7 KB
