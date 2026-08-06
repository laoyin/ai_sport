# AI Sport Training

This folder contains a CPU-friendly training baseline for repetition counting based on:

- `YOLO26n-pose` keypoints
- handcrafted motion features already used in the Android app
- a lightweight `Conv1D + Tiny Transformer` sequence model

## Goal

Train a model that takes a fixed-length pose feature window and predicts:

- per-frame motion stage labels
- per-window action class labels

The final repetition count should still come from a small state machine over the stage predictions. This keeps the result more stable and easier to debug on device.

## Recommended Sample Format

Export one JSON object per frame, or one JSON array per video, with at least:

```json
{
  "video_id": "pushup_001",
  "frame_idx": 123,
  "time_ms": 8200,
  "sport_type": "push_up",
  "stage_label": "down",
  "score": 0.91,
  "keypoints": [[x, y, c], [x, y, c], "... 17 items total"],
  "features": {
    "pushup_angle": 92.3,
    "squat_angle": 176.0,
    "pushup_depth": 0.84,
    "torso_linearity": 0.88,
    "torso_horizontal": 0.91,
    "torso_vertical": 0.09,
    "left_elbow_angle": 90.2,
    "right_elbow_angle": 94.1,
    "left_knee_angle": 176.8,
    "right_knee_angle": 175.5,
    "hip_to_shoulder_y_diff": -0.62,
    "hip_to_wrist_y_diff": 0.33
  }
}
```

## Feature Design

Each frame is converted into a `55`-dim feature vector:

1. `12` upper/lower body keypoints with normalized `x, y, conf`
   - indices: `5,6,7,8,9,10,11,12,13,14,15,16`
   - dims: `12 * 3 = 36`
2. handcrafted features
   - dims: `12`
3. temporal deltas for key motion indicators
   - dims: `6`
4. global pose score
   - dims: `1`

Total: `36 + 12 + 6 + 1 = 55`

## Labels

Recommended window action labels:

- `background`
- `push_up`
- `sit_up`

Recommended frame stage labels:

- `background`
- `up`
- `down`
- `transition`

For sit-up data, you can either:

- reuse the same generic stage names, or
- map them in a task-specific way such as `lie`, `top`, `transition`

If you want a single shared model, keep the generic 4-class stage space.

## Train On CPU

This baseline is intentionally small enough for CPU training:

- sequence length: `32`
- feature dim: `55`
- model dim: `96`
- transformer layers: `2`
- attention heads: `4`

Suggested first run:

```bash
python ai_sport/training/train.py --data D:/datasets/ai_sport/train.json --epochs 20 --batch-size 16
```

## Suggested Workflow

1. Export frame-level pose records from the Android pipeline or an offline pose script.
2. Label `sport_type` and `stage_label`.
3. Train the baseline model in this folder.
4. Validate with:
   - frame stage accuracy / F1
   - window action accuracy
   - repetition MAE after state-machine counting
5. Export to ONNX.
6. Convert ONNX to MNN after accuracy is stable.




编译模型：
docker run -it --rm `
  -v "D:\open-project\ali_ai_match\MNN\MNN:/workspace/MNN" `
  -v "D:\open-project\ali_ai_match\ai_sport:/workspace/ai_sport" `
  -w /workspace/MNN `
  mnn:v1.0 /bin/bash


/workspace/MNN/build-linux-converter/MNNConvert   -f ONNX   --modelFile /workspace/ai_sport/rep_counter.onnx   --MNNModel /workspace/ai_sport/rep_counter.mnn   --bizCode AI_SPORT




python ai_sport/training/train.py `
  --data D:\open-project\ali_ai_match\ai_sport\ai_sport_labels `
   --epochs 150 `
   --batch-size 16 `
   --val-ratio 0.2 `
   --split-seed 42 `



python ai_sport/training/predict_videos.py `
   --data D:\open-project\ali_ai_match\ai_sport\ai_sport_labels `
   --counts D:\open-project\ali_ai_match\ai_sport\ai_sport_labels\counts.json



python ai_sport/training/export_onnx.py --ckpt D:\open-project\ali_ai_match\ai_sport\training\checkpoints\best_conv_tiny_transformer.pt --output D:\open-project\ali_ai_match\ai_sport\rep_counter.onnx


 /workspace/MNN/build-linux-converter/MNNConvert   -f ONNX   --modelFile /workspace/ai_sport/rep_counter.onnx   --MNNModel /workspace/ai_sport/rep_counter.mnn   --bizCode AI_SPORT






 python ai_sport/training/predict_videos.py `     
>>   --data D:\open-project\ali_ai_match\ai_sport\ai_sport_labels `
>>   --counts D:\open-project\ali_ai_match\ai_sport\ai_sport_labels\counts.json
checkpoint=ai_sport/training/checkpoints/best_conv_tiny_transformer.pt
videos=104
video_action_acc=1.0000
count_mae=0.2821
count_exact_match=0.8462
album_video_auto_0ms_10031ms_20260715_000653 | pred_action=push_up | pred_count=4 | true_count=5 | err=-1
album_video_auto_0ms_12450ms_20260712_145518 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
album_video_auto_0ms_14150ms_20260703_143344 | pred_action=push_up | pred_count=10 | true_count=10 | err=+0
album_video_auto_0ms_19876ms_20260723_101955 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
album_video_auto_0ms_22245ms_20260714_004742 | pred_action=push_up | pred_count=9 | true_count=10 | err=-1
album_video_auto_0ms_23267ms_20260712_150011 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
album_video_auto_0ms_2601ms_20260714_004528 | pred_action=push_up | pred_count=2 | true_count=2 | err=+0
album_video_auto_0ms_27367ms_20260712_150138 | pred_action=push_up | pred_count=10 | true_count=10 | err=+0
album_video_auto_0ms_27367ms_20260712_150234 | pred_action=push_up | pred_count=10 | true_count=10 | err=+0
album_video_auto_0ms_30897ms_20260714_003156 | pred_action=push_up | pred_count=0 | true_count=5 | err=-5
album_video_auto_0ms_3112ms_20260715_000617 | pred_action=push_up | pred_count=4 | true_count=4 | err=+0
album_video_auto_0ms_31500ms_20260712_144413 | pred_action=push_up | pred_count=26 | true_count=25 | err=+1
album_video_auto_0ms_4273ms_20260714_004432 | pred_action=push_up | pred_count=4 | true_count=4 | err=+0
album_video_auto_0ms_5294ms_20260714_004659 | pred_action=push_up | pred_count=3
album_video_auto_0ms_5851ms_20260714_004606 | pred_action=push_up | pred_count=4
album_video_auto_0ms_68415ms_20260715_000157 | pred_action=push_up | pred_count=0 | true_count=5 | err=-5
album_video_auto_0ms_7523ms_20260714_004811 | pred_action=push_up | pred_count=8
album_video_auto_0ms_7709ms_20260715_000717 | pred_action=push_up | pred_count=5 | true_count=6 | err=-1
album_video_auto_0ms_8127ms_20260714_004852 | pred_action=push_up | pred_count=6
album_video_auto_0ms_8410ms_20260703_144929 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
album_video_auto_0ms_9706ms_20260723_102752 | pred_action=push_up | pred_count=10 | true_count=10 | err=+0
live_workout_auto_0ms_111612ms_20260715_231449 | pred_action=push_up | pred_count=5 | true_count=3 | err=+2
live_workout_auto_0ms_111612ms_20260715_231511 | pred_action=push_up | pred_count=5       
live_workout_auto_0ms_115693ms_20260721_001931 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_115693ms_20260721_001949 | pred_action=push_up | pred_count=5 | true_count=4 | err=+1
live_workout_auto_0ms_135948ms_20260722_184300 | pred_action=background | pred_count=0    
live_workout_auto_0ms_135948ms_20260722_184323 | pred_action=background | pred_count=0    
live_workout_auto_0ms_150948ms_20260723_131707 | pred_action=background | pred_count=0    
live_workout_auto_0ms_16793ms_20260724_083345 | pred_action=background | pred_count=0     
live_workout_auto_0ms_22459ms_20260724_083902 | pred_action=background | pred_count=0     
live_workout_auto_0ms_28523ms_20260722_184514 | pred_action=background | pred_count=0     
live_workout_auto_0ms_28523ms_20260722_184536 | pred_action=background | pred_count=0     
live_workout_auto_0ms_31721ms_20260725_103648 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_31721ms_20260725_103742 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_33874ms_20260724_173425 | pred_action=background | pred_count=0     
live_workout_auto_0ms_34820ms_20260725_130817 | pred_action=push_up | pred_count=6 | true_count=5 | err=+1
live_workout_auto_0ms_36486ms_20260724_084557 | pred_action=background | pred_count=0     
live_workout_auto_0ms_37086ms_20260724_174247 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_37086ms_20260724_174334 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_37186ms_20260724_084708 | pred_action=push_up | pred_count=1 | true_count=1 | err=+0
live_workout_auto_0ms_37753ms_20260725_130517 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_37753ms_20260725_130625 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_39985ms_20260722_193444 | pred_action=background | pred_count=0     
live_workout_auto_0ms_39985ms_20260722_193458 | pred_action=background | pred_count=0     
live_workout_auto_0ms_41551ms_20260720_223822 | pred_action=push_up | pred_count=3 | true_count=3 | err=+0
live_workout_auto_0ms_41551ms_20260720_223838 | pred_action=push_up | pred_count=3 | true_count=3 | err=+0
live_workout_auto_0ms_41551ms_20260720_223918 | pred_action=push_up | pred_count=3 | true_count=3 | err=+0
live_workout_auto_0ms_44816ms_20260725_103344 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_44816ms_20260725_103421 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_45373ms_20260715_231631 | pred_action=background | pred_count=0     
live_workout_auto_0ms_45373ms_20260715_231651 | pred_action=background | pred_count=0     
live_workout_auto_0ms_46082ms_20260725_103522 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_46082ms_20260725_103539 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_47682ms_20260725_100402 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_47682ms_20260725_100458 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_48571ms_20260720_230105 | pred_action=push_up | pred_count=3 | true_count=3 | err=+0
live_workout_auto_0ms_48571ms_20260720_230129 | pred_action=push_up | pred_count=3 | true_count=3 | err=+0
live_workout_auto_0ms_49148ms_20260720_235025 | pred_action=push_up | pred_count=4 | true_count=4 | err=+0
live_workout_auto_0ms_49915ms_20260723_085826 | pred_action=background | pred_count=0     
live_workout_auto_0ms_49915ms_20260723_085846 | pred_action=background | pred_count=0     
live_workout_auto_0ms_52613ms_20260720_224903 | pred_action=push_up | pred_count=3 | true_count=3 | err=+0
live_workout_auto_0ms_54903ms_20260715_234044 | pred_action=push_up | pred_count=3 | true_count=3 | err=+0
live_workout_auto_0ms_54903ms_20260715_234102 | pred_action=push_up | pred_count=3 | true_count=3 | err=+0
live_workout_auto_0ms_54903ms_20260715_234133 | pred_action=push_up | pred_count=3 | true_count=3 | err=+0
live_workout_auto_0ms_55812ms_20260729_223952 | pred_action=push_up | pred_count=10 | true_count=10 | err=+0
live_workout_auto_0ms_57178ms_20260725_103900 | pred_action=push_up | pred_count=6 | true_count=6 | err=+0
live_workout_auto_0ms_57178ms_20260725_103922 | pred_action=push_up | pred_count=6 | true_count=6 | err=+0
live_workout_auto_0ms_57178ms_20260725_103948 | pred_action=push_up | pred_count=6 | true_count=6 | err=+0
live_workout_auto_0ms_57178ms_20260725_104707 | pred_action=push_up | pred_count=6 | true_count=6 | err=+0
live_workout_auto_0ms_59511ms_20260722_193027 | pred_action=push_up | pred_count=2 | true_count=2 | err=+0
live_workout_auto_0ms_59587ms_20260728_232100 | pred_action=push_up | pred_count=11 | true_count=11 | err=+0
live_workout_auto_0ms_59587ms_20260728_232130 | pred_action=push_up | pred_count=11 | true_count=11 | err=+0
live_workout_auto_0ms_59667ms_20260720_230951 | pred_action=push_up | pred_count=3 | true_count=3 | err=+0
live_workout_auto_0ms_59667ms_20260720_231022 | pred_action=push_up | pred_count=3 | true_count=4 | err=-1
live_workout_auto_0ms_59744ms_20260722_003603 | pred_action=background | pred_count=0     
live_workout_auto_0ms_60951ms_20260722_005004 | pred_action=push_up | pred_count=4 | true_count=4 | err=+0
live_workout_auto_0ms_60951ms_20260722_005103 | pred_action=push_up | pred_count=4 | true_count=4 | err=+0
live_workout_auto_0ms_64519ms_20260721_001552 | pred_action=push_up | pred_count=11 | true_count=11 | err=+0
live_workout_auto_0ms_64519ms_20260721_001646 | pred_action=push_up | pred_count=11 | true_count=11 | err=+0
live_workout_auto_0ms_67023ms_20260722_000923 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_67023ms_20260722_001039 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_67908ms_20260721_001341 | pred_action=push_up | pred_count=6 | true_count=6 | err=+0
live_workout_auto_0ms_69177ms_20260720_221852 | pred_action=push_up | pred_count=6 | true_count=6 | err=+0
live_workout_auto_0ms_69177ms_20260720_221922 | pred_action=push_up | pred_count=6 | true_count=6 | err=+0
live_workout_auto_0ms_70740ms_20260722_191949 | pred_action=background | pred_count=0     
live_workout_auto_0ms_70740ms_20260722_192009 | pred_action=background | pred_count=0     
live_workout_auto_0ms_70773ms_20260723_100648 | pred_action=background | pred_count=0     
live_workout_auto_0ms_72539ms_20260725_100625 | pred_action=push_up | pred_count=4 | true_count=4 | err=+0
live_workout_auto_0ms_74572ms_20260725_100838 | pred_action=push_up | pred_count=4 | true_count=4 | err=+0
live_workout_auto_0ms_75173ms_20260722_014303 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_76150ms_20260715_231847 | pred_action=push_up | pred_count=6 | true_count=6 | err=+0
live_workout_auto_0ms_76150ms_20260715_231906 | pred_action=push_up | pred_count=6 | true_count=6 | err=+0
live_workout_auto_0ms_76150ms_20260715_231923 | pred_action=push_up | pred_count=6 | true_count=6 | err=+0
live_workout_auto_0ms_78271ms_20260728_230803 | pred_action=push_up | pred_count=10 | true_count=10 | err=+0
live_workout_auto_0ms_8263ms_20260722_003920 | pred_action=background | pred_count=0      
live_workout_auto_0ms_94867ms_20260716_002645 | pred_action=push_up | pred_count=10 | true_count=10 | err=+0
live_workout_auto_0ms_94867ms_20260716_002708 | pred_action=push_up | pred_count=10 | true_count=10 | err=+0
live_workout_boxing_0ms_88743ms_20260804_190756 | pred_action=background | pred_count=0   
live_workout_pushup_0ms_31731ms_20260804_001450 | pred_action=push_up | pred_count=2 | true_count=4 | err=-2
live_workout_pushup_0ms_46016ms_20260726_002100 | pred_action=push_up | pred_count=7 | true_count=7 | err=+0
live_workout_pushup_0ms_46016ms_20260726_002123 | pred_action=push_up | pred_count=7 | true_count=7 | err=+0
live_workout_pushup_0ms_46016ms_20260726_002147 | pred_action=push_up | pred_count=7 | true_count=7 | err=+0
live_workout_pushup_0ms_50562ms_20260805_011553 | pred_action=push_up | pred_count=7 | true_count=7 | err=+0
live_workout_pushup_0ms_61985ms_20260805_004935 | pred_action=push_up | pred_count=8 | true_count=9 | err=-1
(.venv) PS D:\open-project\ali_ai_match> 
(.venv) PS D:\open-project\ali_ai_match>
(.venv) PS D:\open-project\ali_ai_match> python ai_sport/training/predict_videos.py `
>>   --data D:\open-project\ali_ai_match\ai_sport\ai_sport_labels `
>>   --counts D:\open-project\ali_ai_match\ai_sport\ai_sport_labels\counts.json
checkpoint=ai_sport/training/checkpoints/best_conv_tiny_transformer.pt
videos=103
video_action_acc=1.0000
count_mae=0.2857
count_exact_match=0.8442
album_video_auto_0ms_10031ms_20260715_000653 | pred_action=push_up | pred_count=4 | true_count=5 | err=-1
album_video_auto_0ms_12450ms_20260712_145518 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
album_video_auto_0ms_14150ms_20260703_143344 | pred_action=push_up | pred_count=10 | true_count=10 | err=+0
album_video_auto_0ms_19876ms_20260723_101955 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
album_video_auto_0ms_22245ms_20260714_004742 | pred_action=push_up | pred_count=9 | true_count=10 | err=-1
album_video_auto_0ms_23267ms_20260712_150011 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
album_video_auto_0ms_2601ms_20260714_004528 | pred_action=push_up | pred_count=2 | true_count=2 | err=+0
album_video_auto_0ms_27367ms_20260712_150138 | pred_action=push_up | pred_count=10 | true_count=10 | err=+0
album_video_auto_0ms_27367ms_20260712_150234 | pred_action=push_up | pred_count=10 | true_count=10 | err=+0
album_video_auto_0ms_30897ms_20260714_003156 | pred_action=push_up | pred_count=0 | true_count=5 | err=-5
album_video_auto_0ms_3112ms_20260715_000617 | pred_action=push_up | pred_count=4 | true_count=4 | err=+0
album_video_auto_0ms_31500ms_20260712_144413 | pred_action=push_up | pred_count=26 | true_count=25 | err=+1
album_video_auto_0ms_4273ms_20260714_004432 | pred_action=push_up | pred_count=4 | true_count=4 | err=+0
album_video_auto_0ms_5294ms_20260714_004659 | pred_action=push_up | pred_count=3
album_video_auto_0ms_5851ms_20260714_004606 | pred_action=push_up | pred_count=4
album_video_auto_0ms_68415ms_20260715_000157 | pred_action=push_up | pred_count=0 | true_count=5 | err=-5
album_video_auto_0ms_7523ms_20260714_004811 | pred_action=push_up | pred_count=8
album_video_auto_0ms_7709ms_20260715_000717 | pred_action=push_up | pred_count=5 | true_count=6 | err=-1
album_video_auto_0ms_8127ms_20260714_004852 | pred_action=push_up | pred_count=6
album_video_auto_0ms_8410ms_20260703_144929 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
album_video_auto_0ms_9706ms_20260723_102752 | pred_action=push_up | pred_count=10 | true_count=10 | err=+0
live_workout_auto_0ms_111612ms_20260715_231449 | pred_action=push_up | pred_count=5 | true_count=3 | err=+2
live_workout_auto_0ms_111612ms_20260715_231511 | pred_action=push_up | pred_count=5       
live_workout_auto_0ms_115693ms_20260721_001931 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_115693ms_20260721_001949 | pred_action=push_up | pred_count=5 | true_count=4 | err=+1
live_workout_auto_0ms_135948ms_20260722_184300 | pred_action=background | pred_count=0    
live_workout_auto_0ms_135948ms_20260722_184323 | pred_action=background | pred_count=0    
live_workout_auto_0ms_150948ms_20260723_131707 | pred_action=background | pred_count=0    
live_workout_auto_0ms_16793ms_20260724_083345 | pred_action=background | pred_count=0     
live_workout_auto_0ms_22459ms_20260724_083902 | pred_action=background | pred_count=0     
live_workout_auto_0ms_28523ms_20260722_184514 | pred_action=background | pred_count=0     
live_workout_auto_0ms_28523ms_20260722_184536 | pred_action=background | pred_count=0     
live_workout_auto_0ms_31721ms_20260725_103648 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_31721ms_20260725_103742 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_33874ms_20260724_173425 | pred_action=background | pred_count=0     
live_workout_auto_0ms_34820ms_20260725_130817 | pred_action=push_up | pred_count=6 | true_count=5 | err=+1
live_workout_auto_0ms_36486ms_20260724_084557 | pred_action=background | pred_count=0     
live_workout_auto_0ms_37086ms_20260724_174247 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_37086ms_20260724_174334 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_37186ms_20260724_084708 | pred_action=push_up | pred_count=1 | true_count=1 | err=+0
live_workout_auto_0ms_37753ms_20260725_130517 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_37753ms_20260725_130625 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_39985ms_20260722_193444 | pred_action=background | pred_count=0     
live_workout_auto_0ms_39985ms_20260722_193458 | pred_action=background | pred_count=0     
live_workout_auto_0ms_41551ms_20260720_223822 | pred_action=push_up | pred_count=3 | true_count=3 | err=+0
live_workout_auto_0ms_41551ms_20260720_223838 | pred_action=push_up | pred_count=3 | true_count=3 | err=+0
live_workout_auto_0ms_41551ms_20260720_223918 | pred_action=push_up | pred_count=3 | true_count=3 | err=+0
live_workout_auto_0ms_44816ms_20260725_103344 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_44816ms_20260725_103421 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_45373ms_20260715_231631 | pred_action=background | pred_count=0     
live_workout_auto_0ms_45373ms_20260715_231651 | pred_action=background | pred_count=0     
live_workout_auto_0ms_46082ms_20260725_103522 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_46082ms_20260725_103539 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_47682ms_20260725_100402 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_47682ms_20260725_100458 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_48571ms_20260720_230105 | pred_action=push_up | pred_count=3 | true_count=3 | err=+0
live_workout_auto_0ms_48571ms_20260720_230129 | pred_action=push_up | pred_count=3 | true_count=3 | err=+0
live_workout_auto_0ms_49148ms_20260720_235025 | pred_action=push_up | pred_count=4 | true_count=4 | err=+0
live_workout_auto_0ms_49915ms_20260723_085826 | pred_action=background | pred_count=0     
live_workout_auto_0ms_49915ms_20260723_085846 | pred_action=background | pred_count=0     
live_workout_auto_0ms_52613ms_20260720_224903 | pred_action=push_up | pred_count=3 | true_count=3 | err=+0
live_workout_auto_0ms_54903ms_20260715_234044 | pred_action=push_up | pred_count=3 | true_count=3 | err=+0
live_workout_auto_0ms_54903ms_20260715_234102 | pred_action=push_up | pred_count=3 | true_count=3 | err=+0
live_workout_auto_0ms_54903ms_20260715_234133 | pred_action=push_up | pred_count=3 | true_count=3 | err=+0
live_workout_auto_0ms_55812ms_20260729_223952 | pred_action=push_up | pred_count=10 | true_count=10 | err=+0
live_workout_auto_0ms_57178ms_20260725_103900 | pred_action=push_up | pred_count=6 | true_count=6 | err=+0
live_workout_auto_0ms_57178ms_20260725_103922 | pred_action=push_up | pred_count=6 | true_count=6 | err=+0
live_workout_auto_0ms_57178ms_20260725_103948 | pred_action=push_up | pred_count=6 | true_count=6 | err=+0
live_workout_auto_0ms_57178ms_20260725_104707 | pred_action=push_up | pred_count=6 | true_count=6 | err=+0
live_workout_auto_0ms_59511ms_20260722_193027 | pred_action=push_up | pred_count=2 | true_count=2 | err=+0
live_workout_auto_0ms_59587ms_20260728_232100 | pred_action=push_up | pred_count=11 | true_count=11 | err=+0
live_workout_auto_0ms_59587ms_20260728_232130 | pred_action=push_up | pred_count=11 | true_count=11 | err=+0
live_workout_auto_0ms_59667ms_20260720_230951 | pred_action=push_up | pred_count=3 | true_count=3 | err=+0
live_workout_auto_0ms_59667ms_20260720_231022 | pred_action=push_up | pred_count=3 | true_count=4 | err=-1
live_workout_auto_0ms_59744ms_20260722_003603 | pred_action=background | pred_count=0     
live_workout_auto_0ms_60951ms_20260722_005004 | pred_action=push_up | pred_count=4 | true_count=4 | err=+0
live_workout_auto_0ms_60951ms_20260722_005103 | pred_action=push_up | pred_count=4 | true_count=4 | err=+0
live_workout_auto_0ms_64519ms_20260721_001552 | pred_action=push_up | pred_count=11 | true_count=11 | err=+0
live_workout_auto_0ms_64519ms_20260721_001646 | pred_action=push_up | pred_count=11 | true_count=11 | err=+0
live_workout_auto_0ms_67023ms_20260722_000923 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_67023ms_20260722_001039 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_67908ms_20260721_001341 | pred_action=push_up | pred_count=6 | true_count=6 | err=+0
live_workout_auto_0ms_69177ms_20260720_221852 | pred_action=push_up | pred_count=6 | true_count=6 | err=+0
live_workout_auto_0ms_69177ms_20260720_221922 | pred_action=push_up | pred_count=6 | true_count=6 | err=+0
live_workout_auto_0ms_70740ms_20260722_191949 | pred_action=background | pred_count=0     
live_workout_auto_0ms_70740ms_20260722_192009 | pred_action=background | pred_count=0     
live_workout_auto_0ms_70773ms_20260723_100648 | pred_action=background | pred_count=0     
live_workout_auto_0ms_72539ms_20260725_100625 | pred_action=push_up | pred_count=4 | true_count=4 | err=+0
live_workout_auto_0ms_74572ms_20260725_100838 | pred_action=push_up | pred_count=4 | true_count=4 | err=+0
live_workout_auto_0ms_75173ms_20260722_014303 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_76150ms_20260715_231847 | pred_action=push_up | pred_count=6 | true_count=6 | err=+0
live_workout_auto_0ms_76150ms_20260715_231906 | pred_action=push_up | pred_count=6 | true_count=6 | err=+0
live_workout_auto_0ms_76150ms_20260715_231923 | pred_action=push_up | pred_count=6 | true_count=6 | err=+0
live_workout_auto_0ms_78271ms_20260728_230803 | pred_action=push_up | pred_count=10 | true_count=10 | err=+0
live_workout_auto_0ms_8263ms_20260722_003920 | pred_action=background | pred_count=0      
live_workout_auto_0ms_94867ms_20260716_002645 | pred_action=push_up | pred_count=10 | true_count=10 | err=+0
live_workout_auto_0ms_94867ms_20260716_002708 | pred_action=push_up | pred_count=10 | true_count=10 | err=+0
live_workout_boxing_0ms_88743ms_20260804_190756 | pred_action=background | pred_count=0   
live_workout_pushup_0ms_31731ms_20260804_001450 | pred_action=push_up | pred_count=2 | true_count=4 | err=-2
live_workout_pushup_0ms_46016ms_20260726_002100 | pred_action=push_up | pred_count=7 | true_count=7 | err=+0
live_workout_pushup_0ms_46016ms_20260726_002123 | pred_action=push_up | pred_count=7 | true_count=7 | err=+0
live_workout_pushup_0ms_46016ms_20260726_002147 | pred_action=push_up | pred_count=7 | true_count=7 | err=+0
live_workout_pushup_0ms_61985ms_20260805_004935 | pred_action=push_up | pred_count=8 | true_count=9 | err=-1
(.venv) PS D:\open-project\ali_ai_match> 
(.venv) PS D:\open-project\ali_ai_match>
(.venv) PS D:\open-project\ali_ai_match> python ai_sport/training/predict_videos.py `
>>   --data D:\open-project\ali_ai_match\ai_sport\ai_sport_labels `
>>   --counts D:\open-project\ali_ai_match\ai_sport\ai_sport_labels\counts.json
checkpoint=ai_sport/training/checkpoints/best_conv_tiny_transformer.pt
videos=103
video_action_acc=1.0000
count_mae=0.2857
count_exact_match=0.8442
album_video_auto_0ms_10031ms_20260715_000653 | pred_action=push_up | pred_count=4 | true_count=5 | err=-1
album_video_auto_0ms_12450ms_20260712_145518 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
album_video_auto_0ms_14150ms_20260703_143344 | pred_action=push_up | pred_count=10 | true_count=10 | err=+0
album_video_auto_0ms_19876ms_20260723_101955 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
album_video_auto_0ms_22245ms_20260714_004742 | pred_action=push_up | pred_count=9 | true_count=10 | err=-1
album_video_auto_0ms_23267ms_20260712_150011 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
album_video_auto_0ms_2601ms_20260714_004528 | pred_action=push_up | pred_count=2 | true_count=2 | err=+0
album_video_auto_0ms_27367ms_20260712_150138 | pred_action=push_up | pred_count=10 | true_count=10 | err=+0
album_video_auto_0ms_27367ms_20260712_150234 | pred_action=push_up | pred_count=10 | true_count=10 | err=+0
album_video_auto_0ms_30897ms_20260714_003156 | pred_action=push_up | pred_count=0 | true_count=5 | err=-5
album_video_auto_0ms_3112ms_20260715_000617 | pred_action=push_up | pred_count=4 | true_count=4 | err=+0
album_video_auto_0ms_31500ms_20260712_144413 | pred_action=push_up | pred_count=26 | true_count=25 | err=+1
album_video_auto_0ms_4273ms_20260714_004432 | pred_action=push_up | pred_count=4 | true_count=4 | err=+0
album_video_auto_0ms_5294ms_20260714_004659 | pred_action=push_up | pred_count=3
album_video_auto_0ms_5851ms_20260714_004606 | pred_action=push_up | pred_count=4
album_video_auto_0ms_68415ms_20260715_000157 | pred_action=push_up | pred_count=0 | true_count=5 | err=-5
album_video_auto_0ms_7523ms_20260714_004811 | pred_action=push_up | pred_count=8
album_video_auto_0ms_7709ms_20260715_000717 | pred_action=push_up | pred_count=5 | true_count=6 | err=-1
album_video_auto_0ms_8127ms_20260714_004852 | pred_action=push_up | pred_count=6
album_video_auto_0ms_8410ms_20260703_144929 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
album_video_auto_0ms_9706ms_20260723_102752 | pred_action=push_up | pred_count=10 | true_count=10 | err=+0
live_workout_auto_0ms_111612ms_20260715_231449 | pred_action=push_up | pred_count=5 | true_count=3 | err=+2
live_workout_auto_0ms_111612ms_20260715_231511 | pred_action=push_up | pred_count=5       
live_workout_auto_0ms_115693ms_20260721_001931 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_115693ms_20260721_001949 | pred_action=push_up | pred_count=5 | true_count=4 | err=+1
live_workout_auto_0ms_135948ms_20260722_184300 | pred_action=background | pred_count=0    
live_workout_auto_0ms_135948ms_20260722_184323 | pred_action=background | pred_count=0    
live_workout_auto_0ms_150948ms_20260723_131707 | pred_action=background | pred_count=0    
live_workout_auto_0ms_16793ms_20260724_083345 | pred_action=background | pred_count=0     
live_workout_auto_0ms_22459ms_20260724_083902 | pred_action=background | pred_count=0     
live_workout_auto_0ms_28523ms_20260722_184514 | pred_action=background | pred_count=0     
live_workout_auto_0ms_28523ms_20260722_184536 | pred_action=background | pred_count=0     
live_workout_auto_0ms_31721ms_20260725_103648 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_31721ms_20260725_103742 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_33874ms_20260724_173425 | pred_action=background | pred_count=0     
live_workout_auto_0ms_34820ms_20260725_130817 | pred_action=push_up | pred_count=6 | true_count=5 | err=+1
live_workout_auto_0ms_36486ms_20260724_084557 | pred_action=background | pred_count=0     
live_workout_auto_0ms_37086ms_20260724_174247 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_37086ms_20260724_174334 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_37186ms_20260724_084708 | pred_action=push_up | pred_count=1 | true_count=1 | err=+0
live_workout_auto_0ms_37753ms_20260725_130517 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_37753ms_20260725_130625 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_39985ms_20260722_193444 | pred_action=background | pred_count=0     
live_workout_auto_0ms_39985ms_20260722_193458 | pred_action=background | pred_count=0     
live_workout_auto_0ms_41551ms_20260720_223822 | pred_action=push_up | pred_count=3 | true_count=3 | err=+0
live_workout_auto_0ms_41551ms_20260720_223838 | pred_action=push_up | pred_count=3 | true_count=3 | err=+0
live_workout_auto_0ms_41551ms_20260720_223918 | pred_action=push_up | pred_count=3 | true_count=3 | err=+0
live_workout_auto_0ms_44816ms_20260725_103344 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_44816ms_20260725_103421 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_45373ms_20260715_231631 | pred_action=background | pred_count=0     
live_workout_auto_0ms_45373ms_20260715_231651 | pred_action=background | pred_count=0     
live_workout_auto_0ms_46082ms_20260725_103522 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_46082ms_20260725_103539 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_47682ms_20260725_100402 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_47682ms_20260725_100458 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_48571ms_20260720_230105 | pred_action=push_up | pred_count=3 | true_count=3 | err=+0
live_workout_auto_0ms_48571ms_20260720_230129 | pred_action=push_up | pred_count=3 | true_count=3 | err=+0
live_workout_auto_0ms_49148ms_20260720_235025 | pred_action=push_up | pred_count=4 | true_count=4 | err=+0
live_workout_auto_0ms_49915ms_20260723_085826 | pred_action=background | pred_count=0     
live_workout_auto_0ms_49915ms_20260723_085846 | pred_action=background | pred_count=0     
live_workout_auto_0ms_52613ms_20260720_224903 | pred_action=push_up | pred_count=3 | true_count=3 | err=+0
live_workout_auto_0ms_54903ms_20260715_234044 | pred_action=push_up | pred_count=3 | true_count=3 | err=+0
live_workout_auto_0ms_54903ms_20260715_234102 | pred_action=push_up | pred_count=3 | true_count=3 | err=+0
live_workout_auto_0ms_54903ms_20260715_234133 | pred_action=push_up | pred_count=3 | true_count=3 | err=+0
live_workout_auto_0ms_55812ms_20260729_223952 | pred_action=push_up | pred_count=10 | true_count=10 | err=+0
live_workout_auto_0ms_57178ms_20260725_103900 | pred_action=push_up | pred_count=6 | true_count=6 | err=+0
live_workout_auto_0ms_57178ms_20260725_103922 | pred_action=push_up | pred_count=6 | true_count=6 | err=+0
live_workout_auto_0ms_57178ms_20260725_103948 | pred_action=push_up | pred_count=6 | true_count=6 | err=+0
live_workout_auto_0ms_57178ms_20260725_104707 | pred_action=push_up | pred_count=6 | true_count=6 | err=+0
live_workout_auto_0ms_59511ms_20260722_193027 | pred_action=push_up | pred_count=2 | true_count=2 | err=+0
live_workout_auto_0ms_59587ms_20260728_232100 | pred_action=push_up | pred_count=11 | true_count=11 | err=+0
live_workout_auto_0ms_59587ms_20260728_232130 | pred_action=push_up | pred_count=11 | true_count=11 | err=+0
live_workout_auto_0ms_59667ms_20260720_230951 | pred_action=push_up | pred_count=3 | true_count=3 | err=+0
live_workout_auto_0ms_59667ms_20260720_231022 | pred_action=push_up | pred_count=3 | true_count=4 | err=-1
live_workout_auto_0ms_59744ms_20260722_003603 | pred_action=background | pred_count=0     
live_workout_auto_0ms_60951ms_20260722_005004 | pred_action=push_up | pred_count=4 | true_count=4 | err=+0
live_workout_auto_0ms_60951ms_20260722_005103 | pred_action=push_up | pred_count=4 | true_count=4 | err=+0
live_workout_auto_0ms_64519ms_20260721_001552 | pred_action=push_up | pred_count=11 | true_count=11 | err=+0
live_workout_auto_0ms_64519ms_20260721_001646 | pred_action=push_up | pred_count=11 | true_count=11 | err=+0
live_workout_auto_0ms_67023ms_20260722_000923 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_67023ms_20260722_001039 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_67908ms_20260721_001341 | pred_action=push_up | pred_count=6 | true_count=6 | err=+0
live_workout_auto_0ms_69177ms_20260720_221852 | pred_action=push_up | pred_count=6 | true_count=6 | err=+0
live_workout_auto_0ms_69177ms_20260720_221922 | pred_action=push_up | pred_count=6 | true_count=6 | err=+0
live_workout_auto_0ms_70740ms_20260722_191949 | pred_action=background | pred_count=0     
live_workout_auto_0ms_70740ms_20260722_192009 | pred_action=background | pred_count=0     
live_workout_auto_0ms_70773ms_20260723_100648 | pred_action=background | pred_count=0     
live_workout_auto_0ms_72539ms_20260725_100625 | pred_action=push_up | pred_count=4 | true_count=4 | err=+0
live_workout_auto_0ms_74572ms_20260725_100838 | pred_action=push_up | pred_count=4 | true_count=4 | err=+0
live_workout_auto_0ms_75173ms_20260722_014303 | pred_action=push_up | pred_count=5 | true_count=5 | err=+0
live_workout_auto_0ms_76150ms_20260715_231847 | pred_action=push_up | pred_count=6 | true_count=6 | err=+0
live_workout_auto_0ms_76150ms_20260715_231906 | pred_action=push_up | pred_count=6 | true_count=6 | err=+0
live_workout_auto_0ms_76150ms_20260715_231923 | pred_action=push_up | pred_count=6 | true_count=6 | err=+0
live_workout_auto_0ms_78271ms_20260728_230803 | pred_action=push_up | pred_count=10 | true_count=10 | err=+0
live_workout_auto_0ms_8263ms_20260722_003920 | pred_action=background | pred_count=0      
live_workout_auto_0ms_94867ms_20260716_002645 | pred_action=push_up | pred_count=10 | true_count=10 | err=+0
live_workout_auto_0ms_94867ms_20260716_002708 | pred_action=push_up | pred_count=10 | true_count=10 | err=+0
live_workout_boxing_0ms_88743ms_20260804_190756 | pred_action=background | pred_count=0   
live_workout_pushup_0ms_31731ms_20260804_001450 | pred_action=push_up | pred_count=2 | true_count=4 | err=-2
live_workout_pushup_0ms_46016ms_20260726_002100 | pred_action=push_up | pred_count=7 | true_count=7 | err=+0
live_workout_pushup_0ms_46016ms_20260726_002123 | pred_action=push_up | pred_count=7 | true_count=7 | err=+0
live_workout_pushup_0ms_46016ms_20260726_002147 | pred_action=push_up | pred_count=7 | true_count=7 | err=+0
live_workout_pushup_0ms_61985ms_20260805_004935 | pred_action=push_up | pred_count=8 | true_count=9 | err=-1