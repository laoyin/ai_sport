@echo off
REM ============================================================
REM YOLO26n-Pose 微调训练一键脚本
REM ============================================================

echo.
echo ============================================================
echo  YOLO26n-Pose 微调训练流程
echo ============================================================
echo.

REM 检查 Python
python --version >nul 2>&1
if errorlevel 1 (
    echo [错误] 未找到 Python，请先安装 Python 3.8+
    pause
    exit /b 1
)

REM 检查 ultralytics 是否安装
python -c "import ultralytics" >nul 2>&1
if errorlevel 1 (
    echo [步骤 0] 安装依赖...
    echo.
    echo 正在安装 ultralytics ...
    pip install ultralytics
    if errorlevel 1 (
        echo [错误] 安装失败，请检查网络连接
        pause
        exit /b 1
    )
    echo.
    echo 安装完成!
    echo.
)

REM 步骤 1: 准备数据集
echo [步骤 1/3] 准备数据集...
python training\yolo_pose_train\prepare_dataset.py
if errorlevel 1 (
    echo [错误] 数据集准备失败
    pause
    exit /b 1
)
echo.

REM 步骤 2: 训练模型
echo [步骤 2/3] 开始训练...
echo.
echo 提示:
echo   - 如果有 GPU: 脚本会自动使用 GPU
echo   - 如果只有 CPU: 训练会较慢，建议减少 epochs
echo   - 按 Ctrl+C 可中断训练，下次运行加 --resume 可恢复
echo.
python training\yolo_pose_train\train.py --epochs 100 --batch 16 --freeze 10
if errorlevel 1 (
    echo [错误] 训练失败
    pause
    exit /b 1
)
echo.

REM 步骤 3: 导出 ONNX
echo [步骤 3/3] 导出 ONNX 模型...
python training\yolo_pose_train\export_onnx.py --simplify
if errorlevel 1 (
    echo [警告] ONNX 导出失败，但训练已完成
    echo 手动导出: python training\yolo_pose_train\export_onnx.py
    pause
    exit /b 0
)

echo.
echo ============================================================
echo  训练流程完成!
echo ============================================================
echo.
echo 输出文件:
echo   训练结果: runs\yolo_pose\train\
echo   最佳模型: runs\yolo_pose\train\weights\best.pt
echo   ONNX 模型: yolo26n-pose-finetuned.onnx
echo.
echo 下一步: 转换为 MNN
echo   MNNConvert -f ONNX --modelFile yolo26n-pose-finetuned.onnx --MNNModel yolo26n-pose-finetuned.mnn --bizCode AI_SPORT
echo.
pause
